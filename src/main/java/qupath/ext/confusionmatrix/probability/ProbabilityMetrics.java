package qupath.ext.confusionmatrix.probability;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.lib.objects.PathObject;

import java.util.*;

/**
 * Computes probability-based classification metrics from per-object probability vectors
 * and ground truth labels.
 * <p>
 * Metrics computed:
 * <ul>
 *   <li><b>Log-Loss</b> (cross-entropy) - measures confidence calibration</li>
 *   <li><b>Brier Score</b> - mean squared error of probability estimates</li>
 *   <li><b>AUC-ROC</b> - area under ROC curve, per-class (one-vs-rest)</li>
 *   <li><b>PR-AUC</b> - area under precision-recall curve, per-class (one-vs-rest)</li>
 *   <li><b>Calibration</b> - predicted vs actual probability bins per class</li>
 * </ul>
 *
 * @author Michael Nelson
 */
public final class ProbabilityMetrics {

    private static final Logger logger = LoggerFactory.getLogger(ProbabilityMetrics.class);

    private static final double EPSILON = 1e-15;
    private static final int NUM_CALIBRATION_BINS = 10;

    private ProbabilityMetrics() {
        // Static utility class
    }

    /**
     * Computes all probability-based metrics.
     *
     * @param probResult   the probability extraction result
     * @param groundTruth  map from PathObject to ground truth class name
     * @return computed metrics, or null if insufficient data
     */
    public static ProbabilityMetricsResult compute(ProbabilityResult probResult,
                                                    Map<PathObject, String> groundTruth) {
        if (probResult == null || groundTruth == null) {
            return null;
        }

        List<String> classNames = probResult.classNames();
        int k = classNames.size();

        // Build class name -> index lookup
        Map<String, Integer> classIndex = new HashMap<>();
        for (int i = 0; i < k; i++) {
            classIndex.put(classNames.get(i), i);
        }

        // Filter to objects that have BOTH probabilities and ground truth
        List<PathObject> validObjects = new ArrayList<>();
        List<double[]> validProbs = new ArrayList<>();
        List<Integer> validTrueClass = new ArrayList<>();

        for (var entry : probResult.probabilities().entrySet()) {
            PathObject obj = entry.getKey();
            String gtClass = groundTruth.get(obj);
            if (gtClass == null) continue;

            Integer gtIdx = classIndex.get(gtClass);
            if (gtIdx == null) continue;

            validObjects.add(obj);
            validProbs.add(entry.getValue());
            validTrueClass.add(gtIdx);
        }

        int n = validObjects.size();
        if (n == 0) {
            logger.warn("No objects have both probabilities and ground truth labels");
            return null;
        }

        logger.info("Computing probability metrics for {} objects across {} classes", n, k);

        // Compute overall metrics
        double logLoss = computeLogLoss(validProbs, validTrueClass, k);
        double brierScore = computeBrierScore(validProbs, validTrueClass, k);

        // Compute per-class metrics (one-vs-rest)
        Map<String, Double> aucRoc = new LinkedHashMap<>();
        Map<String, Double> prAuc = new LinkedHashMap<>();
        Map<String, List<CalibrationBin>> calibration = new LinkedHashMap<>();

        for (int c = 0; c < k; c++) {
            String className = classNames.get(c);

            // Extract binary labels and scores for this class
            double[] scores = new double[n];
            boolean[] labels = new boolean[n];
            int positiveCount = 0;

            for (int i = 0; i < n; i++) {
                scores[i] = validProbs.get(i)[c];
                labels[i] = validTrueClass.get(i) == c;
                if (labels[i]) positiveCount++;
            }

            // AUC-ROC (needs both positive and negative examples)
            if (positiveCount > 0 && positiveCount < n) {
                aucRoc.put(className, computeAucRoc(scores, labels));
                prAuc.put(className, computePrAuc(scores, labels));
            } else {
                logger.debug("Skipping AUC for class '{}': {} positives out of {} total",
                        className, positiveCount, n);
                aucRoc.put(className, Double.NaN);
                prAuc.put(className, Double.NaN);
            }

            // Calibration (always computed)
            calibration.put(className, computeCalibration(scores, labels, NUM_CALIBRATION_BINS));
        }

        return new ProbabilityMetricsResult(logLoss, brierScore, aucRoc, prAuc,
                calibration, n, k);
    }

    /**
     * Computes log-loss (cross-entropy loss).
     * <p>
     * Formula: -1/N * sum(log(max(p_true, epsilon)))
     */
    private static double computeLogLoss(List<double[]> probs, List<Integer> trueClass, int k) {
        double sum = 0;
        int n = probs.size();

        for (int i = 0; i < n; i++) {
            int trueIdx = trueClass.get(i);
            double pTrue = probs.get(i)[trueIdx];
            // Clamp to prevent log(0)
            pTrue = Math.max(pTrue, EPSILON);
            pTrue = Math.min(pTrue, 1.0 - EPSILON);
            sum += Math.log(pTrue);
        }

        return -sum / n;
    }

    /**
     * Computes the Brier score (multi-class version).
     * <p>
     * Formula: 1/N * sum(sum_k((p_k - y_k)^2))
     * where y_k is 1 if true class == k, else 0.
     */
    private static double computeBrierScore(List<double[]> probs, List<Integer> trueClass, int k) {
        double sum = 0;
        int n = probs.size();

        for (int i = 0; i < n; i++) {
            double[] p = probs.get(i);
            int trueIdx = trueClass.get(i);
            for (int c = 0; c < k; c++) {
                double y = (c == trueIdx) ? 1.0 : 0.0;
                double diff = p[c] - y;
                sum += diff * diff;
            }
        }

        return sum / n;
    }

    /**
     * Computes the area under the ROC curve using the trapezoidal rule.
     * <p>
     * Sorts samples by descending score, then sweeps a threshold to compute
     * (FPR, TPR) pairs.
     */
    private static double computeAucRoc(double[] scores, boolean[] labels) {
        int n = scores.length;

        // Create indices sorted by descending score
        Integer[] indices = new Integer[n];
        for (int i = 0; i < n; i++) indices[i] = i;
        Arrays.sort(indices, (a, b) -> Double.compare(scores[b], scores[a]));

        int totalPositive = 0;
        int totalNegative = 0;
        for (boolean label : labels) {
            if (label) totalPositive++;
            else totalNegative++;
        }

        if (totalPositive == 0 || totalNegative == 0) {
            return Double.NaN;
        }

        double auc = 0;
        int tp = 0;
        int fp = 0;
        double prevFpr = 0;
        double prevTpr = 0;

        for (int i = 0; i < n; i++) {
            if (labels[indices[i]]) {
                tp++;
            } else {
                fp++;
            }

            double tpr = (double) tp / totalPositive;
            double fpr = (double) fp / totalNegative;

            // Trapezoidal area
            auc += (fpr - prevFpr) * (tpr + prevTpr) / 2.0;

            prevFpr = fpr;
            prevTpr = tpr;
        }

        return auc;
    }

    /**
     * Computes the area under the precision-recall curve using the trapezoidal rule.
     * <p>
     * Sorts samples by descending score, then sweeps a threshold to compute
     * (Recall, Precision) pairs.
     */
    private static double computePrAuc(double[] scores, boolean[] labels) {
        int n = scores.length;

        // Create indices sorted by descending score
        Integer[] indices = new Integer[n];
        for (int i = 0; i < n; i++) indices[i] = i;
        Arrays.sort(indices, (a, b) -> Double.compare(scores[b], scores[a]));

        int totalPositive = 0;
        for (boolean label : labels) {
            if (label) totalPositive++;
        }

        if (totalPositive == 0) {
            return Double.NaN;
        }

        double auc = 0;
        int tp = 0;
        int fp = 0;
        double prevRecall = 0;
        double prevPrecision = 1.0; // Start at precision=1 when recall=0

        for (int i = 0; i < n; i++) {
            if (labels[indices[i]]) {
                tp++;
            } else {
                fp++;
            }

            double recall = (double) tp / totalPositive;
            double precision = (double) tp / (tp + fp);

            // Trapezoidal area
            auc += (recall - prevRecall) * (precision + prevPrecision) / 2.0;

            prevRecall = recall;
            prevPrecision = precision;
        }

        return auc;
    }

    /**
     * Computes calibration bins for a single class (one-vs-rest).
     * <p>
     * Bins predicted probabilities into equal-width intervals and compares
     * the average predicted probability to the actual fraction of positives.
     */
    private static List<CalibrationBin> computeCalibration(double[] scores, boolean[] labels, int numBins) {
        List<CalibrationBin> bins = new ArrayList<>();
        double binWidth = 1.0 / numBins;

        for (int b = 0; b < numBins; b++) {
            double lower = b * binWidth;
            double upper = (b + 1) * binWidth;

            double sumPredicted = 0;
            int positiveCount = 0;
            int count = 0;

            for (int i = 0; i < scores.length; i++) {
                boolean inBin;
                if (b == numBins - 1) {
                    // Last bin includes upper bound
                    inBin = scores[i] >= lower && scores[i] <= upper;
                } else {
                    inBin = scores[i] >= lower && scores[i] < upper;
                }

                if (inBin) {
                    sumPredicted += scores[i];
                    if (labels[i]) positiveCount++;
                    count++;
                }
            }

            double avgPredicted = count > 0 ? sumPredicted / count : (lower + upper) / 2.0;
            double actualFraction = count > 0 ? (double) positiveCount / count : 0;

            bins.add(new CalibrationBin(lower, upper, avgPredicted, actualFraction, count));
        }

        return bins;
    }
}
