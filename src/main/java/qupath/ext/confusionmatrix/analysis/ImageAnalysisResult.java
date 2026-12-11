package qupath.ext.confusionmatrix.analysis;

import qupath.ext.confusionmatrix.core.MultiClassConfusionMatrix;
import qupath.lib.projects.ProjectImageEntry;

import java.util.*;

/**
 * Holds the confusion matrix analysis result for a single image.
 * <p>
 * Stores the image reference, computed matrix, and outlier status for
 * project-wide analysis where multiple images are compared.
 *
 * @author Michael Nelson
 * @author Kristin Gallik
 */
public class ImageAnalysisResult {

    private final String imageName;
    private final ProjectImageEntry<?> entry;
    private final MultiClassConfusionMatrix matrix;
    private final Map<String, Double> metrics;
    private final Set<String> outlierMetrics;
    private double maxZScore;

    /**
     * Creates a new image analysis result.
     *
     * @param entry the project image entry
     * @param matrix the computed confusion matrix (may be null if analysis failed)
     */
    public ImageAnalysisResult(ProjectImageEntry<?> entry, MultiClassConfusionMatrix matrix) {
        this.entry = entry;
        this.imageName = entry != null ? entry.getImageName() : "Unknown";
        this.matrix = matrix;
        this.metrics = new LinkedHashMap<>();
        this.outlierMetrics = new HashSet<>();
        this.maxZScore = 0.0;

        // Pre-compute metrics if matrix is available
        if (matrix != null && matrix.hasLabeledData()) {
            metrics.put("accuracy", matrix.getOverallAccuracy());
            metrics.put("precision", matrix.getMacroPrecision());
            metrics.put("recall", matrix.getMacroRecall());
            metrics.put("specificity", matrix.getMacroSpecificity());
            metrics.put("f1", matrix.getMacroF1());
        }
    }

    /**
     * Returns the image name.
     * @return the image name
     */
    public String getImageName() {
        return imageName;
    }

    /**
     * Returns the project image entry.
     * @return the project image entry, or null if not from a project
     */
    public ProjectImageEntry<?> getEntry() {
        return entry;
    }

    /**
     * Returns the confusion matrix for this image.
     * @return the confusion matrix, or null if analysis failed
     */
    public MultiClassConfusionMatrix getMatrix() {
        return matrix;
    }

    /**
     * Checks if this result has valid data.
     * @return true if matrix exists and has labeled data
     */
    public boolean hasValidData() {
        return matrix != null && matrix.hasLabeledData();
    }

    /**
     * Gets the number of labeled cells in this image.
     * @return labeled cell count, or 0 if no valid data
     */
    public int getLabeledCount() {
        return matrix != null ? matrix.getTotalLabeled() : 0;
    }

    /**
     * Gets a specific metric value.
     *
     * @param metricName the metric name (accuracy, precision, recall, specificity, f1)
     * @return the metric value, or 0.0 if not available
     */
    public double getMetric(String metricName) {
        return metrics.getOrDefault(metricName.toLowerCase(Locale.ROOT), 0.0);
    }

    /**
     * Returns all computed metrics.
     * @return unmodifiable map of metric name to value
     */
    public Map<String, Double> getMetrics() {
        return Collections.unmodifiableMap(metrics);
    }

    /**
     * Marks a metric as an outlier.
     *
     * @param metricName the metric that is an outlier
     * @param zScore severity: |z| for the z-score methods, IQR units below Q1 for the IQR method
     */
    public void markOutlier(String metricName, double zScore) {
        outlierMetrics.add(metricName.toLowerCase(Locale.ROOT));
        maxZScore = Math.max(maxZScore, Math.abs(zScore));
    }

    /**
     * Clears all outlier flags.
     */
    public void clearOutlierFlags() {
        outlierMetrics.clear();
        maxZScore = 0.0;
    }

    /**
     * Checks if this image is flagged as an outlier for any metric.
     * @return true if any metric is flagged as outlier
     */
    public boolean isOutlier() {
        return !outlierMetrics.isEmpty();
    }

    /**
     * Checks if a specific metric is flagged as an outlier.
     *
     * @param metricName the metric to check
     * @return true if this metric is flagged as outlier
     */
    public boolean isOutlierFor(String metricName) {
        return outlierMetrics.contains(metricName.toLowerCase(Locale.ROOT));
    }

    /**
     * Returns the set of metrics flagged as outliers.
     * @return unmodifiable set of outlier metric names
     */
    public Set<String> getOutlierMetrics() {
        return Collections.unmodifiableSet(outlierMetrics);
    }

    /**
     * Gets the largest outlier severity across all flagged metrics, used to color-code the row.
     *
     * @return the maximum absolute severity (z-score, or IQR units below Q1 for the IQR method),
     *         or 0 if not an outlier
     */
    public double getMaxZScore() {
        return maxZScore;
    }

    @Override
    public String toString() {
        return String.format("ImageAnalysisResult[%s, labeled=%d, outlier=%s]",
                imageName, getLabeledCount(), isOutlier());
    }
}
