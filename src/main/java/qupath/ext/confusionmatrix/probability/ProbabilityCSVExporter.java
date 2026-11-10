package qupath.ext.confusionmatrix.probability;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Exports probability-based metrics to CSV format.
 * <p>
 * Follows the same pattern as the existing {@code CSVExporter} for confusion matrix data.
 *
 * @author Michael Nelson
 */
public final class ProbabilityCSVExporter {

    private static final Logger logger = LoggerFactory.getLogger(ProbabilityCSVExporter.class);

    private ProbabilityCSVExporter() {
        // Static utility class
    }

    /**
     * Exports probability metrics to a CSV file.
     *
     * @param metricsResult the computed probability metrics
     * @param outputFile    the output file
     * @param imageName     the name of the image being analyzed
     * @param classifierName the name of the classifier used
     * @return true if export was successful
     */
    public static boolean exportToCSV(ProbabilityMetricsResult metricsResult, File outputFile,
                                       String imageName, String classifierName) {
        if (metricsResult == null || outputFile == null) {
            logger.warn("Cannot export: metrics result or output file is null");
            return false;
        }

        try (BufferedWriter writer = new BufferedWriter(new FileWriter(outputFile))) {
            // Header with metadata
            writer.write("# Probability Metrics Export");
            writer.newLine();
            writer.write("# Image: " + (imageName != null ? imageName : "Unknown"));
            writer.newLine();
            writer.write("# Classifier: " + (classifierName != null ? classifierName : "Unknown"));
            writer.newLine();
            writer.write("# Date: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date()));
            writer.newLine();
            writer.write("# Objects: " + metricsResult.numObjects());
            writer.newLine();
            writer.write("# Classes: " + metricsResult.numClasses());
            writer.newLine();
            writer.newLine();

            // Overall metrics section
            writer.write("## OVERALL METRICS");
            writer.newLine();
            writer.write("Metric,Value");
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Log-Loss,%.6f", metricsResult.logLoss()));
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Brier Score,%.6f", metricsResult.brierScore()));
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Macro AUC-ROC,%.6f", metricsResult.macroAucRoc()));
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Macro PR-AUC,%.6f", metricsResult.macroPrAuc()));
            writer.newLine();
            writer.newLine();

            // Per-class AUC metrics
            writer.write("## PER-CLASS AUC METRICS");
            writer.newLine();
            writer.write("Class,AUC-ROC,PR-AUC");
            writer.newLine();

            for (var entry : metricsResult.aucRoc().entrySet()) {
                String className = entry.getKey();
                double roc = entry.getValue();
                double pr = metricsResult.prAuc().getOrDefault(className, Double.NaN);
                writer.write(String.format(Locale.ROOT, "%s,%.6f,%.6f",
                        escapeCSV(className),
                        Double.isNaN(roc) ? 0.0 : roc,
                        Double.isNaN(pr) ? 0.0 : pr));
                writer.newLine();
            }
            writer.newLine();

            // Calibration data per class
            writer.write("## CALIBRATION DATA");
            writer.newLine();

            for (var entry : metricsResult.calibration().entrySet()) {
                String className = entry.getKey();
                List<CalibrationBin> bins = entry.getValue();

                writer.write("# Class: " + escapeCSV(className));
                writer.newLine();
                writer.write("Bin Lower,Bin Upper,Avg Predicted,Actual Fraction,Count");
                writer.newLine();

                for (CalibrationBin bin : bins) {
                    writer.write(String.format(Locale.ROOT, "%.2f,%.2f,%.6f,%.6f,%d",
                            bin.lowerBound(), bin.upperBound(),
                            bin.avgPredicted(), bin.actualFraction(),
                            bin.count()));
                    writer.newLine();
                }
                writer.newLine();
            }

            logger.info("Exported probability metrics to {}", outputFile.getAbsolutePath());
            return true;

        } catch (IOException e) {
            logger.error("Error exporting probability metrics to CSV: {}", e.getMessage(), e);
            return false;
        }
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
                : "probability_metrics";
        return baseName + "_prob_metrics_" + timestamp + ".csv";
    }

    /**
     * Escapes a value for CSV format.
     */
    private static String escapeCSV(String value) {
        if (value == null) {
            return "";
        }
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
