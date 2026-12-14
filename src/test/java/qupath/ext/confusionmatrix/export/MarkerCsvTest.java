package qupath.ext.confusionmatrix.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import qupath.ext.confusionmatrix.core.MultiClassConfusionMatrix;

/**
 * Marker-mode CSV: one row per marker with TP, FN, FP, TN and metrics; undefined values as NaN.
 */
class MarkerCsvTest {

    @TempDir
    Path dir;

    @Test
    void oneRowPerMarker() throws Exception {
        Map<String, MultiClassConfusionMatrix> markers = new LinkedHashMap<>();
        markers.put("FoxP3", MultiClassConfusionMatrix.fromCounts(
                List.of("FoxP3+", "FoxP3-"), new int[][] {{1, 2}, {1, 1}}, 0, 5));
        markers.put("CD8", MultiClassConfusionMatrix.fromCounts(
                List.of("CD8+", "CD8-"), new int[][] {{0, 0}, {0, 4}}, 0, 4));
        File out = dir.resolve("markers.csv").toFile();

        assertThat(CSVExporter.exportMarkersToCSV(markers, out, "IMAGE_1")).isTrue();

        assertThat(Files.readAllLines(out.toPath())).contains(
                "Marker,TP,FN,FP,TN,Sensitivity,Specificity,Precision,F1,Accuracy",
                "FoxP3,1,2,1,1,0.3333,0.5000,0.5000,0.4000,0.4000",
                "CD8,0,0,0,4,NaN,1.0000,NaN,NaN,1.0000");
    }
}
