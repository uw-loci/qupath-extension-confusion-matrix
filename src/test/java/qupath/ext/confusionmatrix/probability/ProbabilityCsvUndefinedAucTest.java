package qupath.ext.confusionmatrix.probability;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A class whose AUC is undefined (no positive or no negative cells) is written as NaN,
 * not as 0, which would read as the worst possible score.
 */
class ProbabilityCsvUndefinedAucTest {

    @TempDir
    Path dir;

    @Test
    void undefinedPerClassAucIsWrittenAsNaN() throws Exception {
        File out = dir.resolve("probability.csv").toFile();
        Map<String, Double> auc = new LinkedHashMap<>();
        auc.put("Tumor", 0.875);
        auc.put("Rare", Double.NaN);
        Map<String, Double> pr = new LinkedHashMap<>();
        pr.put("Tumor", 0.5);
        pr.put("Rare", Double.NaN);
        Map<String, List<CalibrationBin>> calibration = new LinkedHashMap<>();
        ProbabilityMetricsResult metrics = new ProbabilityMetricsResult(0.125, 0.0625, auc, pr, calibration, 7, 2);

        assertThat(ProbabilityCSVExporter.exportToCSV(metrics, out, "IMAGE_1", "IHC")).isTrue();

        List<String> lines = Files.readAllLines(out.toPath());
        assertThat(lines).contains("Tumor,0.875000,0.500000", "Rare,NaN,NaN");
    }
}
