package qupath.ext.confusionmatrix.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import qupath.ext.confusionmatrix.analysis.ImageAnalysisResult;
import qupath.ext.confusionmatrix.analysis.ProjectAnalysisResult;
import qupath.ext.confusionmatrix.core.MultiClassConfusionMatrix;
import qupath.ext.confusionmatrix.probability.CalibrationBin;
import qupath.ext.confusionmatrix.probability.ProbabilityCSVExporter;
import qupath.ext.confusionmatrix.probability.ProbabilityMetricsResult;

/**
 * The CSV exports are read by spreadsheets and scripts, so they must not depend
 * on the default locale. String.format without Locale.ROOT writes {@code 0,7500}
 * under a decimal-comma locale, which splits one column into two.
 */
class CsvExportLocaleTest {

    @TempDir
    Path dir;

    /** [[3, 1], [1, 3]]: every per-class and macro metric is 0.75. */
    private static MultiClassConfusionMatrix matrix() {
        return MultiClassConfusionMatrix.fromCounts(
                List.of("Tumor", "Immune"), new int[][] {{3, 1}, {1, 3}}, 2, 10);
    }

    private static <T> T inLocale(String tag, Callable<T> body) throws Exception {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag(tag));
            return body.call();
        } finally {
            Locale.setDefault(previous);
        }
    }

    private static List<String> lines(File file) throws IOException {
        return Files.readAllLines(file.toPath());
    }

    @ParameterizedTest
    @ValueSource(strings = {"de-DE", "tr-TR", "en-US"})
    void singleImageExportUsesDecimalPoints(String tag) throws Exception {
        File out = dir.resolve("single.csv").toFile();
        assertThat(inLocale(tag, () -> CSVExporter.exportToCSV(matrix(), out, "IMAGE_1")))
                .isTrue();
        List<String> lines = lines(out);
        assertThat(lines).contains(
                "Tumor,0.7500,0.7500,0.7500,0.7500,4",
                "Immune,0.7500,0.7500,0.7500,0.7500,4",
                "Overall Accuracy,0.7500",
                "Macro F1,0.7500",
                "Coverage,80.00%");
        assertThat(lines.stream().filter(l -> l.startsWith("# Date: ")).findFirst())
                .get()
                .asString()
                .matches("# Date: \\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d");
    }

    @ParameterizedTest
    @ValueSource(strings = {"de-DE", "tr-TR"})
    void projectExportUsesDecimalPoints(String tag) throws Exception {
        File out = dir.resolve("project.csv").toFile();
        boolean ok = inLocale(tag, () -> {
            ImageAnalysisResult image = new ImageAnalysisResult(null, matrix());
            ProjectAnalysisResult result =
                    ProjectAnalysisResult.aggregate(List.of(image), List.of("Tumor", "Immune"), 5);
            return ProjectCSVExporter.exportToCSV(result, out, "Project", false);
        });
        assertThat(ok).isTrue();
        List<String> lines = lines(out);
        assertThat(lines).contains(
                "Tumor,0.7500,0.7500,0.7500,0.7500,4",
                "Overall Accuracy,0.7500",
                "Unknown,10,8,0.7500,0.7500,0.7500,0.7500,0.7500,,");
    }

    @ParameterizedTest
    @ValueSource(strings = {"de-DE", "tr-TR"})
    void probabilityExportUsesDecimalPoints(String tag) throws Exception {
        File out = dir.resolve("probability.csv").toFile();
        Map<String, Double> auc = new LinkedHashMap<>();
        auc.put("Tumor", 0.875);
        Map<String, Double> pr = new LinkedHashMap<>();
        pr.put("Tumor", 0.5);
        Map<String, List<CalibrationBin>> calibration = new LinkedHashMap<>();
        calibration.put("Tumor", List.of(new CalibrationBin(0.1, 0.2, 0.15, 0.25, 7)));
        ProbabilityMetricsResult metrics = new ProbabilityMetricsResult(0.125, 0.0625, auc, pr, calibration, 7, 2);

        assertThat(inLocale(tag, () -> ProbabilityCSVExporter.exportToCSV(metrics, out, "IMAGE_1", "IHC")))
                .isTrue();
        assertThat(lines(out)).contains(
                "Log-Loss,0.125000",
                "Brier Score,0.062500",
                "Tumor,0.875000,0.500000",
                "0.10,0.20,0.150000,0.250000,7");
    }

    @ParameterizedTest
    @ValueSource(strings = {"tr-TR", "en-US"})
    void metricLookupIgnoresTheDottedI(String tag) throws Exception {
        // Under tr-TR, toLowerCase() without Locale.ROOT turns "PRECISION" into "prec\u0131s\u0131on" and misses the key.
        double precision = inLocale(tag, () -> new ImageAnalysisResult(null, matrix()).getMetric("PRECISION"));
        assertThat(precision).isEqualTo(0.75);
    }
}
