package qupath.ext.confusionmatrix.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import qupath.ext.confusionmatrix.core.MultiClassConfusionMatrix;

/**
 * Pooling per-image matrices when an image has prediction classes, such as None for
 * unclassified cells, that are not in the selected class list.
 */
class ProjectAnalysisResultTest {

    private static ImageAnalysisResult image(List<String> classes, int[][] counts) {
        int total = 0;
        for (int[] row : counts) {
            for (int c : row) {
                total += c;
            }
        }
        return new ImageAnalysisResult(null, MultiClassConfusionMatrix.fromCounts(classes, counts, 0, total));
    }

    @Test
    void unclassifiedCellsStayInThePooledMatrixAsErrors() {
        // Image A: 2 of 10 tumor cells unclassified. Image B: no unclassified cells.
        ImageAnalysisResult a = image(List.of("stroma", "tumor", "None"), new int[][] {
            {10, 0, 0},
            {0, 8, 2},
            {0, 0, 0},
        });
        ImageAnalysisResult b = image(List.of("stroma", "tumor"), new int[][] {
            {5, 0},
            {0, 5},
        });

        ProjectAnalysisResult pooled = ProjectAnalysisResult.aggregate(List.of(a, b), List.of("stroma", "tumor"), 0);
        MultiClassConfusionMatrix m = pooled.getAggregatedMatrix();

        assertEquals(30, m.getTotalLabeled());
        assertEquals(28.0 / 30, m.getOverallAccuracy(), 1e-12);
        assertEquals((1.0 + 13.0 / 15) / 2, m.getBalancedAccuracy(), 1e-12);
        assertTrue(pooled.getAllClasses().contains("None"));
        assertEquals(m.getClassNames(), pooled.getAllClasses());
    }
}
