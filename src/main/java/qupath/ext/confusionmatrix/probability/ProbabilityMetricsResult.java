package qupath.ext.confusionmatrix.probability;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Immutable container for all computed probability-based metrics.
 * <p>
 * Contains overall metrics (log-loss, Brier score), per-class metrics
 * (AUC-ROC, PR-AUC), and calibration data.
 *
 * @author Michael Nelson
 */
public final class ProbabilityMetricsResult {

    private final double logLoss;
    private final double brierScore;
    private final Map<String, Double> aucRoc;
    private final Map<String, Double> prAuc;
    private final Map<String, List<CalibrationBin>> calibration;
    private final int numObjects;
    private final int numClasses;

    /**
     * Creates a new ProbabilityMetricsResult.
     *
     * @param logLoss      overall log-loss (cross-entropy)
     * @param brierScore   overall Brier score
     * @param aucRoc       per-class AUC-ROC values (class name -> AUC)
     * @param prAuc        per-class PR-AUC values (class name -> AUC)
     * @param calibration  per-class calibration bins (class name -> list of bins)
     * @param numObjects   number of objects used in computation
     * @param numClasses   number of classes
     */
    public ProbabilityMetricsResult(double logLoss, double brierScore,
                                     Map<String, Double> aucRoc,
                                     Map<String, Double> prAuc,
                                     Map<String, List<CalibrationBin>> calibration,
                                     int numObjects, int numClasses) {
        this.logLoss = logLoss;
        this.brierScore = brierScore;
        this.aucRoc = Collections.unmodifiableMap(aucRoc);
        this.prAuc = Collections.unmodifiableMap(prAuc);
        this.calibration = Collections.unmodifiableMap(calibration);
        this.numObjects = numObjects;
        this.numClasses = numClasses;
    }

    /** Overall log-loss (cross-entropy). Lower is better. */
    public double logLoss() {
        return logLoss;
    }

    /** Overall Brier score. Lower is better. Range [0, 2]. */
    public double brierScore() {
        return brierScore;
    }

    /** Per-class AUC-ROC values (one-vs-rest). Higher is better. Range [0, 1]. */
    public Map<String, Double> aucRoc() {
        return aucRoc;
    }

    /** Per-class PR-AUC values (one-vs-rest). Higher is better. Range [0, 1]. */
    public Map<String, Double> prAuc() {
        return prAuc;
    }

    /** Per-class calibration bins. */
    public Map<String, List<CalibrationBin>> calibration() {
        return calibration;
    }

    /** Number of objects used in computation. */
    public int numObjects() {
        return numObjects;
    }

    /** Number of classes. */
    public int numClasses() {
        return numClasses;
    }

    /** @return mean AUC-ROC over all classes; NaN if any class has no positive or no negative objects */
    public double macroAucRoc() {
        if (aucRoc.isEmpty()) return Double.NaN;
        return aucRoc.values().stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
    }

    /** @return mean average precision over all classes; NaN if any class has no positive or no negative objects */
    public double macroPrAuc() {
        if (prAuc.isEmpty()) return Double.NaN;
        return prAuc.values().stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
    }
}
