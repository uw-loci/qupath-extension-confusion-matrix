package qupath.ext.confusionmatrix.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * Resampling engine that computes bootstrap confidence intervals for confusion matrix metrics.
 * <p>
 * The algorithm:
 * <ol>
 *   <li>Flattens the confusion matrix into a list of (actualIdx, predictedIdx) pairs</li>
 *   <li>For each iteration, resamples with replacement from this list</li>
 *   <li>Builds a new confusion matrix from resampled pairs and computes all metrics</li>
 *   <li>Returns sorted distributions for percentile-based confidence intervals</li>
 * </ol>
 * <p>
 * Shows how much each metric moves when the labeled cells are resampled. Cells are
 * treated as independent.
 *
 * @author Michael Nelson
 */
public class BootstrapAnalyzer {

    private static final Logger logger = LoggerFactory.getLogger(BootstrapAnalyzer.class);

    /** Metric keys matching the overall metrics in MultiClassConfusionMatrix. */
    public static final String ACCURACY = "accuracy";
    public static final String BALANCED_ACCURACY = "balancedAccuracy";
    public static final String MACRO_PRECISION = "macroPrecision";
    public static final String MACRO_RECALL = "macroRecall";
    public static final String MACRO_F1 = "macroF1";
    public static final String MACRO_SPECIFICITY = "macroSpecificity";
    public static final String MCC = "mcc";
    public static final String COHENS_KAPPA = "cohensKappa";

    /** Display names for metrics (used in UI and exports). */
    public static final Map<String, String> METRIC_DISPLAY_NAMES;
    static {
        Map<String, String> names = new LinkedHashMap<>();
        names.put(ACCURACY, "Overall Accuracy");
        names.put(BALANCED_ACCURACY, "Balanced Accuracy");
        names.put(MACRO_PRECISION, "Macro Precision");
        names.put(MACRO_RECALL, "Macro Recall");
        names.put(MACRO_F1, "Macro F1");
        names.put(MACRO_SPECIFICITY, "Macro Specificity");
        names.put(MCC, "MCC");
        names.put(COHENS_KAPPA, "Cohen's Kappa");
        METRIC_DISPLAY_NAMES = Collections.unmodifiableMap(names);
    }

    /** All metric keys in computation order. */
    public static final List<String> ALL_METRICS = List.of(
            ACCURACY, BALANCED_ACCURACY, MACRO_PRECISION, MACRO_RECALL,
            MACRO_F1, MACRO_SPECIFICITY, MCC, COHENS_KAPPA
    );

    private final int numIterations;
    private final double confidenceLevel;
    private final Random rng;

    /**
     * Creates a bootstrap analyzer with the specified parameters.
     *
     * @param numIterations number of bootstrap iterations (e.g., 1000)
     * @param confidenceLevel confidence level (e.g., 0.95 for 95% CI)
     */
    public BootstrapAnalyzer(int numIterations, double confidenceLevel) {
        this.numIterations = numIterations;
        this.confidenceLevel = confidenceLevel;
        // Seeded for reproducibility; same iteration count always produces same results
        this.rng = new Random(numIterations);
    }

    /**
     * Creates a bootstrap analyzer with default parameters (1000 iterations, 95% CI).
     */
    public BootstrapAnalyzer() {
        this(1000, 0.95);
    }

    /**
     * Performs bootstrap analysis on the given confusion matrix.
     *
     * @param matrix the confusion matrix to bootstrap
     * @return bootstrap result with sorted distributions for all metrics
     */
    public BootstrapResult analyze(MultiClassConfusionMatrix matrix) {
        if (matrix == null || !matrix.hasLabeledData()) {
            logger.warn("Cannot bootstrap: matrix is null or has no labeled data");
            return null;
        }

        int n = matrix.getClassCount();
        int totalLabeled = matrix.getTotalLabeled();
        List<String> classNames = matrix.getClassNames();

        // Step 1: Flatten matrix into list of (actualIdx, predictedIdx) pairs
        // Store as parallel arrays for efficiency
        int[] actualIndices = new int[totalLabeled];
        int[] predictedIndices = new int[totalLabeled];
        int idx = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int count = matrix.getCount(i, j);
                for (int k = 0; k < count; k++) {
                    actualIndices[idx] = i;
                    predictedIndices[idx] = j;
                    idx++;
                }
            }
        }

        // Step 2: Initialize distribution arrays
        Map<String, double[]> distributions = new LinkedHashMap<>();
        for (String metric : ALL_METRICS) {
            distributions.put(metric, new double[numIterations]);
        }

        // Step 3: Bootstrap iterations
        for (int iter = 0; iter < numIterations; iter++) {
            // Resample with replacement
            int[][] resampledCounts = new int[n][n];
            for (int s = 0; s < totalLabeled; s++) {
                int sampledIdx = rng.nextInt(totalLabeled);
                resampledCounts[actualIndices[sampledIdx]][predictedIndices[sampledIdx]]++;
            }

            // Create lightweight matrix from resampled counts
            MultiClassConfusionMatrix resampled = MultiClassConfusionMatrix.fromCounts(
                    classNames, resampledCounts, 0, totalLabeled);

            for (String metric : ALL_METRICS) {
                distributions.get(metric)[iter] = metricValue(resampled, metric);
            }
        }

        // Step 4: Sort each distribution for percentile-based CI computation
        for (double[] dist : distributions.values()) {
            Arrays.sort(dist);
        }

        logger.info("Bootstrap complete: {} iterations, {}% CI, {} labeled cells",
                numIterations, Math.round(confidenceLevel * 100), totalLabeled);

        return new BootstrapResult(distributions, numIterations, confidenceLevel, "cells", totalLabeled);
    }

    /**
     * Bootstrap over whole images (a cluster bootstrap): each resample draws as many images
     * as given, with replacement, and sums their matrices. The interval then includes how
     * much images differ from each other.
     *
     * @param classNames class names shared by every image's counts
     * @param imageCounts one count matrix per image with labeled data, rows = ground truth
     * @return bootstrap result, or null if no image is given
     */
    public BootstrapResult analyzeImages(List<String> classNames, List<int[][]> imageCounts) {
        if (imageCounts == null || imageCounts.isEmpty()) {
            logger.warn("Cannot bootstrap images: no image has labeled data");
            return null;
        }
        int n = classNames.size();
        int k = imageCounts.size();
        Map<String, double[]> distributions = new LinkedHashMap<>();
        for (String metric : ALL_METRICS) {
            distributions.put(metric, new double[numIterations]);
        }
        for (int iter = 0; iter < numIterations; iter++) {
            int[][] sum = new int[n][n];
            int total = 0;
            for (int draw = 0; draw < k; draw++) {
                int[][] counts = imageCounts.get(rng.nextInt(k));
                for (int i = 0; i < n; i++) {
                    for (int j = 0; j < n; j++) {
                        sum[i][j] += counts[i][j];
                        total += counts[i][j];
                    }
                }
            }
            MultiClassConfusionMatrix resampled = MultiClassConfusionMatrix.fromCounts(classNames, sum, 0, total);
            for (String metric : ALL_METRICS) {
                distributions.get(metric)[iter] = metricValue(resampled, metric);
            }
        }
        for (double[] dist : distributions.values()) {
            Arrays.sort(dist);
        }
        logger.info("Image bootstrap complete: {} iterations, {}% CI, {} images",
                numIterations, Math.round(confidenceLevel * 100), k);
        return new BootstrapResult(distributions, numIterations, confidenceLevel, "images", k);
    }

    /**
     * Returns the value of one bootstrapped metric for a matrix.
     *
     * @param matrix the confusion matrix
     * @param metric one of {@link #ALL_METRICS}
     * @return the metric value
     */
    public static double metricValue(MultiClassConfusionMatrix matrix, String metric) {
        return switch (metric) {
            case ACCURACY -> matrix.getOverallAccuracy();
            case BALANCED_ACCURACY -> matrix.getBalancedAccuracy();
            case MACRO_PRECISION -> matrix.getMacroPrecision();
            case MACRO_RECALL -> matrix.getMacroRecall();
            case MACRO_F1 -> matrix.getMacroF1();
            case MACRO_SPECIFICITY -> matrix.getMacroSpecificity();
            case MCC -> matrix.getMatthewsCorrelationCoefficient();
            case COHENS_KAPPA -> matrix.getCohensKappa();
            default -> throw new IllegalArgumentException("Unknown metric: " + metric);
        };
    }
}
