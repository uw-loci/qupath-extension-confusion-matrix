package qupath.ext.confusionmatrix.probability;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * ROC and precision-recall areas must not depend on the order of objects that share a score.
 */
class ProbabilityMetricsTest {

    private static final double[] SCORES = {1, 1, 1, 1, 0, 0, 0, 0};
    // Same positives per score (3 of 4 at score 1, 1 of 4 at score 0), two orders.
    private static final boolean[] POSITIVES_FIRST = {true, true, true, false, true, false, false, false};
    private static final boolean[] NEGATIVES_FIRST = {false, true, true, true, false, false, false, true};

    @Test
    void aucRocCountsTiesAsHalfAndIgnoresOrder() {
        assertEquals(0.75, ProbabilityMetrics.computeAucRoc(SCORES, POSITIVES_FIRST), 1e-12);
        assertEquals(0.75, ProbabilityMetrics.computeAucRoc(SCORES, NEGATIVES_FIRST), 1e-12);
    }

    @Test
    void prAucIsAveragePrecisionOverDistinctScores() {
        double expected = 0.75 * 0.75 + 0.25 * 0.5;
        assertEquals(expected, ProbabilityMetrics.computePrAuc(SCORES, POSITIVES_FIRST), 1e-12);
        assertEquals(expected, ProbabilityMetrics.computePrAuc(SCORES, NEGATIVES_FIRST), 1e-12);
    }
}
