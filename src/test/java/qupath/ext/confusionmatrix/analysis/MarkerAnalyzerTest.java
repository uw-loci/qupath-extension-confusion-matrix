package qupath.ext.confusionmatrix.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import qupath.ext.confusionmatrix.core.MultiClassConfusionMatrix;
import qupath.lib.objects.PathObject;
import qupath.lib.objects.PathObjects;
import qupath.lib.objects.classes.PathClass;
import qupath.lib.roi.ROIs;

/**
 * Each marker is scored on every labeled cell; a missing component is a negative call.
 */
class MarkerAnalyzerTest {

    private final List<PathObject> cells = new ArrayList<>();
    private final Map<PathObject, PathClass> truth = new LinkedHashMap<>();

    private void cell(String groundTruth, String predicted) {
        PathObject cell = PathObjects.createDetectionObject(
                ROIs.createRectangleROI(cells.size(), 0, 1, 1, null),
                predicted == null ? null : PathClass.fromString(predicted));
        cells.add(cell);
        if (groundTruth != null) {
            truth.put(cell, PathClass.fromString(groundTruth));
        }
    }

    @Test
    void eachComponentIsItsOwnPositiveNegativeCall() {
        cell("Macrophage: FoxP3", "Macrophage: FoxP3"); // Macrophage TP, FoxP3 TP
        cell("Macrophage: FoxP3", "Macrophage");        // Macrophage TP, FoxP3 FN
        cell("Macrophage", "Macrophage: FoxP3");        // Macrophage TP, FoxP3 FP
        cell("Tumor", "Tumor");                         // Macrophage TN, FoxP3 TN
        cell("Tumor: FoxP3", null);                     // Macrophage TN, FoxP3 FN
        cell(null, "Macrophage");                       // no ground truth: not scored

        Map<String, MultiClassConfusionMatrix> m =
                MarkerAnalyzer.score(cells, truth, List.of("Macrophage", "FoxP3"));

        MultiClassConfusionMatrix mac = m.get("Macrophage");
        assertEquals(List.of("Macrophage+", "Macrophage-"), mac.getClassNames());
        assertEquals(3, mac.getCount(0, 0));
        assertEquals(0, mac.getCount(0, 1));
        assertEquals(0, mac.getCount(1, 0));
        assertEquals(2, mac.getCount(1, 1));
        assertEquals(1, mac.getTotalUnlabeled());

        MultiClassConfusionMatrix foxp3 = m.get("FoxP3");
        assertEquals(1, foxp3.getCount(0, 0)); // TP
        assertEquals(2, foxp3.getCount(0, 1)); // FN
        assertEquals(1, foxp3.getCount(1, 0)); // FP
        assertEquals(1, foxp3.getCount(1, 1)); // TN
        assertEquals(1.0 / 3, foxp3.getRecall(0), 1e-12);
        assertEquals(0.5, foxp3.getPrecision(0), 1e-12);
        assertEquals(List.of(2), foxp3.getCellIndices(1, 0));
    }

    @Test
    void componentsAreReadOutermostFirst() {
        assertEquals(List.of("Tumor", "Ki67"),
                List.copyOf(MarkerAnalyzer.components(PathClass.fromString("Tumor: Ki67"))));
        assertEquals(List.of(), List.copyOf(MarkerAnalyzer.components(null)));
    }
}
