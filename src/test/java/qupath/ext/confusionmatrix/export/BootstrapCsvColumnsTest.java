package qupath.ext.confusionmatrix.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import qupath.ext.confusionmatrix.core.BootstrapAnalyzer;
import qupath.ext.confusionmatrix.core.BootstrapResult;
import qupath.ext.confusionmatrix.core.MultiClassConfusionMatrix;

/**
 * The bootstrap section of the CSV reports the measured value of each metric (the number
 * the dialog shows) and the bootstrap median in its own column.
 */
class BootstrapCsvColumnsTest {

    @TempDir
    Path dir;

    private static String row(List<String> lines, String metric) {
        int start = lines.indexOf("## BOOTSTRAP CONFIDENCE INTERVALS");
        return lines.subList(start, lines.size()).stream()
                .filter(l -> l.startsWith(metric + ","))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void valueColumnHoldsTheMeasuredMetric() throws Exception {
        MultiClassConfusionMatrix matrix = MultiClassConfusionMatrix.fromCounts(
                List.of("A", "B", "C"), new int[][] {{9, 1, 2}, {1, 3, 1}, {0, 2, 1}}, 0, 20);
        BootstrapResult bootstrap = new BootstrapAnalyzer(1000, 0.95).analyze(matrix);
        File out = dir.resolve("single.csv").toFile();

        assertThat(CSVExporter.exportToCSV(matrix, out, "IMAGE_1", bootstrap)).isTrue();

        List<String> lines = Files.readAllLines(out.toPath());
        assertThat(lines).contains("Metric,Value,Bootstrap Median,Lower CI,Upper CI,Std Error");
        assertThat(row(lines, "Overall Accuracy").split(",")[1])
                .isEqualTo(String.format(Locale.ROOT, "%.4f", matrix.getOverallAccuracy()));
        assertThat(row(lines, "MCC").split(",")[1])
                .isEqualTo(String.format(Locale.ROOT, "%.4f", matrix.getMatthewsCorrelationCoefficient()));
    }
}
