package qupath.ext.confusionmatrix.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Macro averages and balanced accuracy over a matrix whose "None" column holds
 * unclassified cells that have no ground-truth row of their own.
 */
class MultiClassConfusionMatrixTest {

    // Rows = ground truth, columns = prediction. The 19 unclassified cells sit in
    // the None column; no ground truth is None. Counts from the synthetic tme_00
    // image scored against a single-marker gate.
    private static final List<String> CLASSES =
            List.of("b_cell", "cd8_t", "fibroblast", "helper_t", "macrophage", "tumor", "None");
    private static final int[][] COUNTS = {
        {102, 0, 0, 0, 0, 1, 3},
        {0, 173, 0, 0, 0, 14, 2},
        {0, 0, 396, 0, 0, 0, 8},
        {0, 0, 0, 196, 0, 3, 6},
        {0, 0, 0, 0, 205, 9, 0},
        {0, 0, 0, 0, 0, 412, 0},
        {0, 0, 0, 0, 0, 0, 0},
    };

    private static MultiClassConfusionMatrix matrix() {
        return MultiClassConfusionMatrix.fromCounts(CLASSES, COUNTS, 0, 1530);
    }

    @Test
    void balancedAccuracyIsTheMeanRecallOfClassesWithGroundTruth() {
        double expected = (102.0 / 106 + 173.0 / 189 + 396.0 / 404 + 196.0 / 205 + 205.0 / 214 + 412.0 / 412) / 6;
        assertEquals(expected, matrix().getBalancedAccuracy(), 1e-12);
        assertEquals(expected, matrix().getMacroRecall(), 1e-12);
    }

    @Test
    void macroPrecisionSkipsAClassThatHasNoGroundTruth() {
        double expected = (1.0 + 1.0 + 1.0 + 1.0 + 1.0 + 412.0 / 439) / 6;
        assertEquals(expected, matrix().getMacroPrecision(), 1e-12);
    }

    @Test
    void macroF1AndSpecificitySkipAClassThatHasNoGroundTruth() {
        MultiClassConfusionMatrix m = matrix();
        double f1 = 0;
        double spec = 0;
        for (int i = 0; i < 6; i++) {
            f1 += m.getF1Score(i);
            spec += m.getSpecificity(i);
        }
        assertEquals(f1 / 6, m.getMacroF1(), 1e-12);
        assertEquals(spec / 6, m.getMacroSpecificity(), 1e-12);
    }

    @Test
    void accuracyCountsUnclassifiedCellsAsErrors() {
        assertEquals(1484.0 / 1530, matrix().getOverallAccuracy(), 1e-12);
    }
}
