package qupath.ext.confusionmatrix.export;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.ext.confusionmatrix.core.BootstrapAnalyzer;
import qupath.ext.confusionmatrix.core.BootstrapResult;
import qupath.ext.confusionmatrix.core.MultiClassConfusionMatrix;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/**
 * Exports confusion matrix data to CSV format.
 *
 * @author Michael Nelson
 * @author Kristin Gallik
 */
public class CSVExporter {

    private static final Logger logger = LoggerFactory.getLogger(CSVExporter.class);

    private CSVExporter() {
        // Static utility class
    }

    /**
     * Exports the confusion matrix and metrics to a CSV file (without bootstrap).
     *
     * @param matrix the confusion matrix to export
     * @param outputFile the output file
     * @param imageName the name of the image being analyzed
     * @return true if export was successful
     */
    public static boolean exportToCSV(MultiClassConfusionMatrix matrix, File outputFile, String imageName) {
        return exportToCSV(matrix, outputFile, imageName, null);
    }

    /**
     * Exports the confusion matrix and metrics to a CSV file, optionally including
     * bootstrap confidence intervals.
     *
     * @param matrix the confusion matrix to export
     * @param outputFile the output file
     * @param imageName the name of the image being analyzed
     * @param bootstrap optional bootstrap result (may be null)
     * @return true if export was successful
     */
    public static boolean exportToCSV(MultiClassConfusionMatrix matrix, File outputFile,
                                       String imageName, BootstrapResult bootstrap) {
        if (matrix == null || outputFile == null) {
            logger.warn("Cannot export: matrix or output file is null");
            return false;
        }

        try (BufferedWriter writer = new BufferedWriter(new FileWriter(outputFile))) {
            List<String> classNames = matrix.getClassNames();
            int n = classNames.size();

            // Header with metadata
            writer.write("# Confusion Matrix Export");
            writer.newLine();
            writer.write("# Image: " + (imageName != null ? imageName : "Unknown"));
            writer.newLine();
            writer.write("# Date: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date()));
            writer.newLine();
            writer.write("# Classes: " + n);
            writer.newLine();
            writer.newLine();

            // Confusion Matrix section
            writer.write("## CONFUSION MATRIX");
            writer.newLine();
            writer.write("# Rows = Actual (Ground Truth), Columns = Predicted");
            writer.newLine();

            // Column header row
            writer.write("Actual\\Predicted");
            for (String className : classNames) {
                writer.write("," + escapeCSV(className));
            }
            writer.write(",Row Total");
            writer.newLine();

            // Matrix data rows
            for (int i = 0; i < n; i++) {
                writer.write(escapeCSV(classNames.get(i)));
                int rowTotal = 0;
                for (int j = 0; j < n; j++) {
                    int count = matrix.getCount(i, j);
                    writer.write("," + count);
                    rowTotal += count;
                }
                writer.write("," + rowTotal);
                writer.newLine();
            }

            // Column totals
            writer.write("Column Total");
            int grandTotal = 0;
            for (int j = 0; j < n; j++) {
                int colTotal = matrix.getPredictedTotal(j);
                writer.write("," + colTotal);
                grandTotal += colTotal;
            }
            writer.write("," + grandTotal);
            writer.newLine();
            writer.newLine();

            // Per-class metrics section
            writer.write("## PER-CLASS METRICS");
            writer.newLine();
            writer.write("Class,Precision,Recall,Specificity,F1 Score,Support (Actual Count)");
            writer.newLine();

            for (int i = 0; i < n; i++) {
                writer.write(escapeCSV(classNames.get(i)));
                writer.write(String.format(Locale.ROOT, ",%.4f", matrix.getPrecision(i)));
                writer.write(String.format(Locale.ROOT, ",%.4f", matrix.getRecall(i)));
                writer.write(String.format(Locale.ROOT, ",%.4f", matrix.getSpecificity(i)));
                writer.write(String.format(Locale.ROOT, ",%.4f", matrix.getF1Score(i)));
                writer.write("," + matrix.getActualTotal(i));
                writer.newLine();
            }
            writer.newLine();

            // Overall metrics section
            writer.write("## OVERALL METRICS");
            writer.newLine();
            writer.write("Metric,Value");
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Overall Accuracy,%.4f", matrix.getOverallAccuracy()));
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Macro Precision,%.4f", matrix.getMacroPrecision()));
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Macro Recall,%.4f", matrix.getMacroRecall()));
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Macro F1,%.4f", matrix.getMacroF1()));
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Macro Specificity,%.4f", matrix.getMacroSpecificity()));
            writer.newLine();
            writer.newLine();

            // Bootstrap confidence intervals section (optional)
            if (bootstrap != null) {
                writer.write("## BOOTSTRAP CONFIDENCE INTERVALS");
                writer.newLine();
                writer.write(String.format(Locale.ROOT, "# %d iterations, %.0f%% confidence level, resampled %d %s",
                        bootstrap.getNumIterations(), bootstrap.getConfidenceLevel() * 100,
                        bootstrap.getResampledUnits(), bootstrap.getResamplingUnit()));
                writer.newLine();
                writer.write("Metric,Value,Bootstrap Median,Lower CI,Upper CI,Std Error");
                writer.newLine();

                for (String metricKey : BootstrapAnalyzer.ALL_METRICS) {
                    if (bootstrap.hasMetric(metricKey)) {
                        double[] ci = bootstrap.getConfidenceInterval(metricKey);
                        String displayName = BootstrapAnalyzer.METRIC_DISPLAY_NAMES.get(metricKey);
                        writer.write(String.format(Locale.ROOT, "%s,%.4f,%.4f,%.4f,%.4f,%.4f",
                                escapeCSV(displayName),
                                BootstrapAnalyzer.metricValue(matrix, metricKey),
                                bootstrap.getBootstrapMedian(metricKey),
                                ci[0], ci[1],
                                bootstrap.getStandardError(metricKey)));
                        writer.newLine();
                    }
                }
                writer.newLine();
            }

            // Data summary section
            writer.write("## DATA SUMMARY");
            writer.newLine();
            writer.write("Metric,Value");
            writer.newLine();
            writer.write("Total Cells," + matrix.getTotalCells());
            writer.newLine();
            writer.write("Labeled Cells," + matrix.getTotalLabeled());
            writer.newLine();
            writer.write("Unlabeled Cells," + matrix.getTotalUnlabeled());
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Coverage,%.2f%%", matrix.getCoverage()));
            writer.newLine();

            logger.info("Exported confusion matrix to {}", outputFile.getAbsolutePath());
            return true;

        } catch (IOException e) {
            logger.error("Error exporting to CSV: {}", e.getMessage(), e);
            return false;
        }
    }

    /**
     * Exports marker-mode results: one row per marker with its 2 x 2 counts and metrics.
     * Each matrix has the classes "marker+" (index 0) and "marker-" (index 1). A metric whose
     * denominator is zero is written as NaN.
     *
     * @param markers one 2 x 2 matrix per marker
     * @param outputFile the file to write
     * @param name image or project name
     * @return true if the file was written
     */
    public static boolean exportMarkersToCSV(Map<String, MultiClassConfusionMatrix> markers,
                                             File outputFile, String name) {
        if (markers == null || markers.isEmpty() || outputFile == null) {
            logger.warn("Cannot export: no marker results or no output file");
            return false;
        }
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(outputFile))) {
            writer.write("# Confusion Matrix Export - markers");
            writer.newLine();
            writer.write("# Image: " + (name != null ? name : "Unknown"));
            writer.newLine();
            writer.write("# Date: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date()));
            writer.newLine();
            writer.write("# Each marker is scored positive or negative on every labeled cell;"
                    + " a marker missing from a class counts as negative.");
            writer.newLine();
            writer.newLine();
            writer.write("## MARKER SUMMARY");
            writer.newLine();
            writer.write("Marker,TP,FN,FP,TN,Sensitivity,Specificity,Precision,F1,Accuracy");
            writer.newLine();
            for (var entry : markers.entrySet()) {
                MultiClassConfusionMatrix m = entry.getValue();
                int tp = m.getCount(0, 0);
                int fn = m.getCount(0, 1);
                int fp = m.getCount(1, 0);
                int tn = m.getCount(1, 1);
                writer.write(String.format(Locale.ROOT, "%s,%d,%d,%d,%d,%s,%s,%s,%s,%s",
                        escapeCSV(entry.getKey()), tp, fn, fp, tn,
                        ratio(tp, tp + fn), ratio(tn, tn + fp), ratio(tp, tp + fp),
                        ratio(2 * tp, 2 * tp + fp + fn), ratio(tp + tn, tp + tn + fp + fn)));
                writer.newLine();
            }
            logger.info("Exported marker results to {}", outputFile.getAbsolutePath());
            return true;
        } catch (IOException e) {
            logger.error("Error exporting marker results to CSV: {}", e.getMessage(), e);
            return false;
        }
    }

    private static String ratio(int numerator, int denominator) {
        return denominator > 0 ? String.format(Locale.ROOT, "%.4f", (double) numerator / denominator) : "NaN";
    }

    /**
     * Generates a default filename for the export.
     *
     * @param imageName the image name (optional)
     * @return suggested filename
     */
    public static String generateFilename(String imageName) {
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
        String baseName = (imageName != null && !imageName.isEmpty())
                ? sanitizeFilename(imageName)
                : "confusion_matrix";
        return baseName + "_" + timestamp + ".csv";
    }

    /**
     * Escapes a value for CSV format.
     */
    private static String escapeCSV(String value) {
        if (value == null) {
            return "";
        }
        // If value contains comma, quote, or newline, wrap in quotes and escape quotes
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    /**
     * Sanitizes a filename by removing invalid characters.
     */
    private static String sanitizeFilename(String name) {
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
