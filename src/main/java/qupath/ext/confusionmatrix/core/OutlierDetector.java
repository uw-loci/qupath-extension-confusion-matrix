package qupath.ext.confusionmatrix.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.ext.confusionmatrix.analysis.ImageAnalysisResult;

import java.util.*;

/**
 * Utility class for detecting statistical outliers in image analysis results.
 * <p>
 * Supports multiple detection methods:
 * <ul>
 *   <li>Z-score based: flags values more than N standard deviations from mean</li>
 *   <li>IQR based: flags values below Q1 - 1.5 x IQR (Tukey's lower fence)</li>
 * </ul>
 * <p>
 * Outliers are detected on the LOW end only (poor performance), since high
 * accuracy/F1 is desirable and shouldn't be flagged.
 *
 * @author Michael Nelson
 * @author Kristin Gallik
 */
public class OutlierDetector {

    private static final Logger logger = LoggerFactory.getLogger(OutlierDetector.class);

    /**
     * Outlier detection methods.
     */
    public enum Method {
        /** Flag values more than 1.5 standard deviations below mean */
        ZSCORE_1_5("1.5 sigma", 1.5),
        /** Flag values more than 2 standard deviations below mean */
        ZSCORE_2("2 sigma", 2.0),
        /** Flag values more than 3 standard deviations below mean */
        ZSCORE_3("3 sigma", 3.0),
        /** Flag values below Q1 - 1.5*IQR (Tukey's method) */
        IQR("IQR 1.5x", 1.5);

        private final String displayName;
        private final double threshold;

        Method(String displayName, double threshold) {
            this.displayName = displayName;
            this.threshold = threshold;
        }

        /** @return the label shown in the method selector */
        public String getDisplayName() {
            return displayName;
        }

        /** @return the number of standard deviations, or the IQR multiplier for {@link #IQR} */
        public double getThreshold() {
            return threshold;
        }

        @Override
        public String toString() {
            return displayName;
        }
    }

    /**
     * Available metrics for outlier detection.
     */
    public static final List<String> AVAILABLE_METRICS = List.of(
            "accuracy", "precision", "recall", "specificity", "f1"
    );

    /**
     * Display names for metrics.
     */
    public static final Map<String, String> METRIC_DISPLAY_NAMES = Map.of(
            "accuracy", "Accuracy",
            "precision", "Precision",
            "recall", "Recall",
            "specificity", "Specificity",
            "f1", "F1 Score"
    );

    private OutlierDetector() {
        // Utility class
    }

    /**
     * Detects outliers in a list of image results for specified metrics.
     * <p>
     * Clears any existing outlier flags and marks images that are outliers
     * for any of the specified metrics.
     *
     * @param results the image analysis results to check
     * @param metrics the metrics to check for outliers
     * @param method the detection method to use
     * @param minGap smallest distance below the mean of the images that can be flagged
     */
    public static void detectOutliers(List<ImageAnalysisResult> results,
                                      Set<String> metrics,
                                      Method method,
                                      double minGap) {
        if (results == null || results.isEmpty() || metrics == null || metrics.isEmpty()) {
            return;
        }

        // Clear existing outlier flags
        for (ImageAnalysisResult result : results) {
            result.clearOutlierFlags();
        }

        // Filter to only results with valid data
        List<ImageAnalysisResult> validResults = results.stream()
                .filter(ImageAnalysisResult::hasValidData)
                .toList();

        if (validResults.size() < 3) {
            // Need at least 3 data points for meaningful outlier detection
            logger.debug("Not enough valid results ({}) for outlier detection", validResults.size());
            return;
        }

        // Detect outliers for each selected metric
        for (String metric : metrics) {
            if (method.name().startsWith("ZSCORE")) {
                detectZScoreOutliers(validResults, metric, method.getThreshold(), minGap);
            } else if (method == Method.IQR) {
                detectIQROutliers(validResults, metric, method.getThreshold(), minGap);
            }
        }

        int outlierCount = (int) results.stream()
                .filter(ImageAnalysisResult::isOutlier)
                .count();
        logger.info("Outlier detection complete: {} outliers found using {} method on {} metrics",
                outlierCount, method.getDisplayName(), metrics.size());
    }

    /**
     * Detects outliers using Z-score method.
     * Only flags LOW outliers (poor performance).
     */
    private static void detectZScoreOutliers(List<ImageAnalysisResult> results,
                                             String metric,
                                             double threshold,
                                             double minGap) {
        // Calculate mean and standard deviation
        double[] values = results.stream()
                .mapToDouble(r -> r.getMetric(metric))
                .toArray();

        double mean = calculateMean(values);
        double std = calculateStdDev(values, mean);

        if (std < 0.0001) {
            // All values are essentially the same, no outliers
            return;
        }

        // Flag low outliers
        for (ImageAnalysisResult result : results) {
            double value = result.getMetric(metric);
            double zScore = (value - mean) / std;

            // Only flag if BELOW the mean (low performance is bad)
            if (zScore < -threshold && mean - value >= minGap) {
                result.markOutlier(metric, zScore, reason(metric, value, values, mean,
                        String.format(Locale.ROOT, "more than %s SD below the mean", formatThreshold(threshold)),
                        minGap));
                logger.debug("Outlier detected: {} {} = {} (z-score: {})",
                        result.getImageName(), metric,
                        String.format(Locale.ROOT, "%.4f", value),
                        String.format(Locale.ROOT, "%.2f", zScore));
            }
        }
    }

    /**
     * Detects outliers using IQR (interquartile range) method.
     * Only flags LOW outliers (poor performance).
     */
    private static void detectIQROutliers(List<ImageAnalysisResult> results,
                                          String metric,
                                          double multiplier,
                                          double minGap) {
        // Get sorted values
        double[] values = results.stream()
                .mapToDouble(r -> r.getMetric(metric))
                .sorted()
                .toArray();

        int n = values.length;

        // Calculate Q1, Q3, IQR
        double q1 = percentile(values, 25);
        double q3 = percentile(values, 75);
        double iqr = q3 - q1;

        if (iqr < 0.0001) {
            // Very little variation, no outliers
            return;
        }

        double lowerBound = q1 - multiplier * iqr;
        double mean = calculateMean(values);

        // Flag low outliers
        for (ImageAnalysisResult result : results) {
            double value = result.getMetric(metric);

            if (value < lowerBound && mean - value >= minGap) {
                // Severity = distance below Q1 in IQR units (not a z-score; the color scale treats it as one)
                double zEquivalent = (q1 - value) / iqr;
                result.markOutlier(metric, zEquivalent, reason(metric, value, values, mean,
                        String.format(Locale.ROOT, "below Q1 - %s x IQR (%.3f)", formatThreshold(multiplier), lowerBound),
                        minGap));
                logger.debug("Outlier detected: {} {} = {} (below IQR lower bound {})",
                        result.getImageName(), metric,
                        String.format(Locale.ROOT, "%.4f", value),
                        String.format(Locale.ROOT, "%.4f", lowerBound));
            }
        }
    }

    /**
     * Explains one flag: the value, its distance below the mean, the range of the images and the rule.
     *
     * @param metric metric key
     * @param value this image's value
     * @param values all images' values
     * @param mean mean of all images' values
     * @param rule the statistical rule that the value failed
     * @param minGap the minimum gap that applied
     * @return one sentence for the user
     */
    private static String reason(String metric, double value, double[] values, double mean, String rule, double minGap) {
        double min = Arrays.stream(values).min().orElse(value);
        double max = Arrays.stream(values).max().orElse(value);
        return String.format(Locale.ROOT,
                "%s %.3f is %.3f below the mean of the images (%.3f; range %.3f-%.3f). "
                        + "Flagged because it is %s and at least %s below it.",
                METRIC_DISPLAY_NAMES.getOrDefault(metric, metric), value, mean - value, mean, min, max, rule,
                java.math.BigDecimal.valueOf(minGap).stripTrailingZeros().toPlainString());
    }

    private static String formatThreshold(double t) {
        return t == Math.rint(t) ? String.format(Locale.ROOT, "%.0f", t) : String.format(Locale.ROOT, "%.1f", t);
    }

    /**
     * Calculates the mean of an array of values.
     */
    private static double calculateMean(double[] values) {
        if (values.length == 0) return 0.0;
        double sum = 0.0;
        for (double v : values) {
            sum += v;
        }
        return sum / values.length;
    }

    /**
     * Calculates the standard deviation of an array of values.
     */
    private static double calculateStdDev(double[] values, double mean) {
        if (values.length < 2) return 0.0;
        double sumSq = 0.0;
        for (double v : values) {
            sumSq += (v - mean) * (v - mean);
        }
        return Math.sqrt(sumSq / (values.length - 1)); // Sample standard deviation
    }

    /**
     * Calculates the percentile of a sorted array.
     *
     * @param sortedValues sorted array of values
     * @param percentile the percentile to calculate (0-100)
     * @return the percentile value
     */
    private static double percentile(double[] sortedValues, double percentile) {
        if (sortedValues.length == 0) return 0.0;
        if (sortedValues.length == 1) return sortedValues[0];

        double index = (percentile / 100.0) * (sortedValues.length - 1);
        int lower = (int) Math.floor(index);
        int upper = (int) Math.ceil(index);

        if (lower == upper) {
            return sortedValues[lower];
        }

        double fraction = index - lower;
        return sortedValues[lower] + fraction * (sortedValues[upper] - sortedValues[lower]);
    }

    /**
     * Gets summary statistics for a metric across all results.
     *
     * @param results the image results
     * @param metric the metric to summarize
     * @return map containing min, max, mean, median, std
     */
    public static Map<String, Double> getMetricStatistics(List<ImageAnalysisResult> results, String metric) {
        Map<String, Double> stats = new LinkedHashMap<>();

        List<Double> values = results.stream()
                .filter(ImageAnalysisResult::hasValidData)
                .map(r -> r.getMetric(metric))
                .sorted()
                .toList();

        if (values.isEmpty()) {
            stats.put("min", 0.0);
            stats.put("max", 0.0);
            stats.put("mean", 0.0);
            stats.put("median", 0.0);
            stats.put("std", 0.0);
            return stats;
        }

        double[] arr = values.stream().mapToDouble(Double::doubleValue).toArray();
        double mean = calculateMean(arr);

        stats.put("min", values.get(0));
        stats.put("max", values.get(values.size() - 1));
        stats.put("mean", mean);
        stats.put("median", percentile(arr, 50));
        stats.put("std", calculateStdDev(arr, mean));

        return stats;
    }
}
