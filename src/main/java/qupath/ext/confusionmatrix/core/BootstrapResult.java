package qupath.ext.confusionmatrix.core;

import java.util.*;

/**
 * Immutable container for bootstrap confidence interval results.
 * <p>
 * Holds sorted bootstrap distributions for each metric, allowing computation
 * of confidence intervals via the percentile method, bootstrap medians,
 * and standard errors.
 *
 * @author Michael Nelson
 */
public class BootstrapResult {

    private final Map<String, double[]> distributions;
    private final int numIterations;
    private final double confidenceLevel;
    private final String resamplingUnit;
    private final int resampledUnits;

    /**
     * Creates a bootstrap result from sorted distributions.
     *
     * @param distributions map of metric name to sorted array of bootstrap values
     * @param numIterations number of bootstrap iterations performed
     * @param confidenceLevel confidence level (e.g., 0.95 for 95% CI)
     * @param resamplingUnit what was drawn with replacement: "cells" or "images"
     * @param resampledUnits how many cells or images each resample drew
     */
    public BootstrapResult(Map<String, double[]> distributions, int numIterations, double confidenceLevel,
                           String resamplingUnit, int resampledUnits) {
        // Deep copy to ensure immutability
        this.distributions = new LinkedHashMap<>();
        for (Map.Entry<String, double[]> entry : distributions.entrySet()) {
            this.distributions.put(entry.getKey(), Arrays.copyOf(entry.getValue(), entry.getValue().length));
        }
        this.numIterations = numIterations;
        this.confidenceLevel = confidenceLevel;
        this.resamplingUnit = resamplingUnit;
        this.resampledUnits = resampledUnits;
    }

    /**
     * @return what was drawn with replacement: "cells" or "images"
     */
    public String getResamplingUnit() {
        return resamplingUnit;
    }

    /**
     * @return how many cells or images each resample drew
     */
    public int getResampledUnits() {
        return resampledUnits;
    }

    /**
     * Gets the confidence interval for a metric using the percentile method.
     * <p>
     * For a 95% CI, returns the [2.5th, 97.5th] percentiles of the bootstrap distribution.
     *
     * @param metric the metric name
     * @return double array {lower, upper}, or null if metric not found
     */
    public double[] getConfidenceInterval(String metric) {
        double[] dist = distributions.get(metric);
        if (dist == null || dist.length == 0) {
            return null;
        }

        double alpha = 1.0 - confidenceLevel;
        int lowerIndex = Math.max(0, (int) Math.floor(alpha / 2.0 * dist.length));
        int upperIndex = Math.min(dist.length - 1, (int) Math.ceil((1.0 - alpha / 2.0) * dist.length) - 1);

        return new double[]{dist[lowerIndex], dist[upperIndex]};
    }

    /**
     * Gets the median of the bootstrap distribution for a metric.
     *
     * @param metric the metric name
     * @return median of the bootstrap distribution, or Double.NaN if not found
     */
    public double getBootstrapMedian(String metric) {
        double[] dist = distributions.get(metric);
        if (dist == null || dist.length == 0) {
            return Double.NaN;
        }
        return dist[dist.length / 2];
    }

    /**
     * Gets the standard error (standard deviation of bootstrap distribution) for a metric.
     *
     * @param metric the metric name
     * @return standard error, or Double.NaN if not found
     */
    public double getStandardError(String metric) {
        double[] dist = distributions.get(metric);
        if (dist == null || dist.length == 0) {
            return Double.NaN;
        }

        double mean = 0.0;
        for (double v : dist) {
            mean += v;
        }
        mean /= dist.length;

        double sumSqDiff = 0.0;
        for (double v : dist) {
            double diff = v - mean;
            sumSqDiff += diff * diff;
        }
        return Math.sqrt(sumSqDiff / dist.length);
    }

    /**
     * Returns the set of metric names available in this result.
     *
     * @return set of metric names
     */
    public Set<String> getMetricNames() {
        return Collections.unmodifiableSet(distributions.keySet());
    }

    /**
     * Checks if a metric is present in this result.
     *
     * @param metric the metric name
     * @return true if the metric has bootstrap data
     */
    public boolean hasMetric(String metric) {
        return distributions.containsKey(metric);
    }

    /**
     * Returns the number of bootstrap iterations performed.
     *
     * @return number of iterations
     */
    public int getNumIterations() {
        return numIterations;
    }

    /**
     * Returns the confidence level used.
     *
     * @return confidence level (e.g., 0.95)
     */
    public double getConfidenceLevel() {
        return confidenceLevel;
    }
}
