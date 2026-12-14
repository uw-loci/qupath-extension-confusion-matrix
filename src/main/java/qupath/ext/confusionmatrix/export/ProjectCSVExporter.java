package qupath.ext.confusionmatrix.export;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.ext.confusionmatrix.analysis.ImageAnalysisResult;
import qupath.ext.confusionmatrix.analysis.ProjectAnalysisResult;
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
import java.util.Locale;

/**
 * Exports project-wide confusion matrix analysis results to CSV format.
 * <p>
 * The export includes:
 * <ul>
 *   <li>Aggregated confusion matrix across all images</li>
 *   <li>Aggregated metrics</li>
 *   <li>Per-image summary with metrics and outlier flags</li>
 *   <li>Per-image confusion matrices (optional)</li>
 * </ul>
 *
 * @author Michael Nelson
 * @author Kristin Gallik
 */
public class ProjectCSVExporter {

    private static final Logger logger = LoggerFactory.getLogger(ProjectCSVExporter.class);

    private ProjectCSVExporter() {
        // Static utility class
    }

    /**
     * Exports project analysis results to a CSV file (without bootstrap).
     *
     * @param result the project analysis result
     * @param outputFile the output file
     * @param projectName the name of the project
     * @param includePerImageMatrices whether to include individual image matrices
     * @return true if export was successful
     */
    public static boolean exportToCSV(ProjectAnalysisResult result, File outputFile,
                                      String projectName, boolean includePerImageMatrices) {
        return exportToCSV(result, outputFile, projectName, includePerImageMatrices, null);
    }

    /**
     * Exports project analysis results to a CSV file, optionally including
     * bootstrap confidence intervals.
     *
     * @param result the project analysis result
     * @param outputFile the output file
     * @param projectName the name of the project
     * @param includePerImageMatrices whether to include individual image matrices
     * @param bootstrap optional bootstrap result (may be null)
     * @return true if export was successful
     */
    public static boolean exportToCSV(ProjectAnalysisResult result, File outputFile,
                                      String projectName, boolean includePerImageMatrices,
                                      BootstrapResult bootstrap) {
        if (result == null || outputFile == null) {
            logger.warn("Cannot export: result or output file is null");
            return false;
        }

        try (BufferedWriter writer = new BufferedWriter(new FileWriter(outputFile))) {
            MultiClassConfusionMatrix aggregated = result.getAggregatedMatrix();
            List<String> classNames = result.getAllClasses();
            int n = classNames.size();

            // Header with metadata
            writer.write("# Project Confusion Matrix Export");
            writer.newLine();
            writer.write("# Project: " + (projectName != null ? projectName : "Unknown"));
            writer.newLine();
            writer.write("# Date: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date()));
            writer.newLine();
            writer.write("# Images analyzed: " + result.getImageResults().size());
            writer.newLine();
            writer.write("# Images with valid data: " + result.getValidImageCount());
            writer.newLine();
            writer.write("# Classes: " + n);
            writer.newLine();
            writer.write("# Total labeled cells: " + result.getTotalLabeledCells());
            writer.newLine();
            writer.write("# Analysis time: " + result.getAnalysisTimeMs() + " ms");
            writer.newLine();
            writer.write("# Outliers detected: " + result.getOutlierCount());
            writer.newLine();
            writer.newLine();

            // Aggregated Confusion Matrix section
            writer.write("## AGGREGATED CONFUSION MATRIX");
            writer.newLine();
            writer.write("# Rows = Actual (Ground Truth), Columns = Predicted");
            writer.newLine();
            writer.write("# Values are summed across all analyzed images");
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
                    int count = aggregated.getCount(i, j);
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
                int colTotal = aggregated.getPredictedTotal(j);
                writer.write("," + colTotal);
                grandTotal += colTotal;
            }
            writer.write("," + grandTotal);
            writer.newLine();
            writer.newLine();

            // Aggregated per-class metrics section
            writer.write("## AGGREGATED PER-CLASS METRICS");
            writer.newLine();
            writer.write("Class,Precision,Recall,Specificity,F1 Score,Support (Actual Count)");
            writer.newLine();

            for (int i = 0; i < n; i++) {
                writer.write(escapeCSV(classNames.get(i)));
                writer.write(String.format(Locale.ROOT, ",%.4f", aggregated.getPrecision(i)));
                writer.write(String.format(Locale.ROOT, ",%.4f", aggregated.getRecall(i)));
                writer.write(String.format(Locale.ROOT, ",%.4f", aggregated.getSpecificity(i)));
                writer.write(String.format(Locale.ROOT, ",%.4f", aggregated.getF1Score(i)));
                writer.write("," + aggregated.getActualTotal(i));
                writer.newLine();
            }
            writer.newLine();

            // Aggregated overall metrics section
            writer.write("## AGGREGATED OVERALL METRICS");
            writer.newLine();
            writer.write("Metric,Value");
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Overall Accuracy,%.4f", aggregated.getOverallAccuracy()));
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Macro Precision,%.4f", aggregated.getMacroPrecision()));
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Macro Recall,%.4f", aggregated.getMacroRecall()));
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Macro Specificity,%.4f", aggregated.getMacroSpecificity()));
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Macro F1,%.4f", aggregated.getMacroF1()));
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
                                BootstrapAnalyzer.metricValue(result.getAggregatedMatrix(), metricKey),
                                bootstrap.getBootstrapMedian(metricKey),
                                ci[0], ci[1],
                                bootstrap.getStandardError(metricKey)));
                        writer.newLine();
                    }
                }
                writer.newLine();
            }

            // Data summary
            writer.write("## DATA SUMMARY");
            writer.newLine();
            writer.write("Metric,Value");
            writer.newLine();
            writer.write("Total Cells," + aggregated.getTotalCells());
            writer.newLine();
            writer.write("Labeled Cells," + aggregated.getTotalLabeled());
            writer.newLine();
            writer.write("Unlabeled Cells," + aggregated.getTotalUnlabeled());
            writer.newLine();
            writer.write(String.format(Locale.ROOT, "Coverage,%.2f%%", aggregated.getCoverage()));
            writer.newLine();
            writer.newLine();

            // Per-image summary section
            writer.write("## PER-IMAGE SUMMARY");
            writer.newLine();
            writer.write("Image,Cells,Labeled,Accuracy,Precision,Recall,Specificity,F1,Outlier,Outlier Metrics");
            writer.newLine();

            for (ImageAnalysisResult imgResult : result.getImageResults()) {
                writer.write(escapeCSV(imgResult.getImageName()));

                if (imgResult.hasValidData()) {
                    MultiClassConfusionMatrix imgMatrix = imgResult.getMatrix();
                    writer.write("," + imgMatrix.getTotalCells());
                    writer.write("," + imgMatrix.getTotalLabeled());
                    writer.write(String.format(Locale.ROOT, ",%.4f", imgResult.getMetric("accuracy")));
                    writer.write(String.format(Locale.ROOT, ",%.4f", imgResult.getMetric("precision")));
                    writer.write(String.format(Locale.ROOT, ",%.4f", imgResult.getMetric("recall")));
                    writer.write(String.format(Locale.ROOT, ",%.4f", imgResult.getMetric("specificity")));
                    writer.write(String.format(Locale.ROOT, ",%.4f", imgResult.getMetric("f1")));
                    writer.write("," + (imgResult.isOutlier() ? "YES" : ""));
                    writer.write("," + String.join("; ", imgResult.getOutlierMetrics()));
                } else {
                    writer.write(",0,0,N/A,N/A,N/A,N/A,N/A,,No valid data");
                }
                writer.newLine();
            }
            writer.newLine();

            // Per-image matrices (optional)
            if (includePerImageMatrices) {
                writer.write("## PER-IMAGE CONFUSION MATRICES");
                writer.newLine();
                writer.newLine();

                for (ImageAnalysisResult imgResult : result.getImageResults()) {
                    if (!imgResult.hasValidData()) {
                        continue;
                    }

                    MultiClassConfusionMatrix imgMatrix = imgResult.getMatrix();
                    List<String> imgClassNames = imgMatrix.getClassNames();

                    writer.write("### " + escapeCSV(imgResult.getImageName()));
                    writer.newLine();

                    // Column header row
                    writer.write("Actual\\Predicted");
                    for (String className : imgClassNames) {
                        writer.write("," + escapeCSV(className));
                    }
                    writer.newLine();

                    // Matrix data rows
                    for (int i = 0; i < imgClassNames.size(); i++) {
                        writer.write(escapeCSV(imgClassNames.get(i)));
                        for (int j = 0; j < imgClassNames.size(); j++) {
                            writer.write("," + imgMatrix.getCount(i, j));
                        }
                        writer.newLine();
                    }
                    writer.newLine();
                }
            }

            logger.info("Exported project confusion matrix to {}", outputFile.getAbsolutePath());
            return true;

        } catch (IOException e) {
            logger.error("Error exporting to CSV: {}", e.getMessage(), e);
            return false;
        }
    }

    /**
     * Generates a default filename for the project export.
     *
     * @param projectName the project name (optional)
     * @return suggested filename
     */
    public static String generateFilename(String projectName) {
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
        String baseName = (projectName != null && !projectName.isEmpty())
                ? sanitizeFilename(projectName)
                : "project_confusion_matrix";
        return baseName + "_" + timestamp + ".csv";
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
