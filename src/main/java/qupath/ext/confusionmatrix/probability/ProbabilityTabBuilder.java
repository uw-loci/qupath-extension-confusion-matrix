package qupath.ext.confusionmatrix.probability;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.ext.confusionmatrix.analysis.MultiClassAnalyzer;
import qupath.ext.confusionmatrix.core.ClassDiscovery;
import qupath.ext.confusionmatrix.ui.DialogOwner;
import qupath.lib.gui.QuPathGUI;
import qupath.lib.images.ImageData;
import qupath.lib.objects.PathObject;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Builds the "Probability Metrics" JavaFX Tab for the confusion matrix dialog.
 * <p>
 * Provides a UI for:
 * <ul>
 *   <li>Selecting a classifier file</li>
 *   <li>Extracting per-class probability vectors</li>
 *   <li>Displaying overall and per-class probability metrics</li>
 *   <li>Showing calibration data per class</li>
 *   <li>Exporting results to CSV</li>
 * </ul>
 *
 * @author Michael Nelson
 */
public final class ProbabilityTabBuilder {

    private static final Logger logger = LoggerFactory.getLogger(ProbabilityTabBuilder.class);

    private ProbabilityTabBuilder() {
        // Static utility class
    }

    /**
     * Creates the Probability Metrics tab.
     *
     * @param qupath    the QuPath instance
     * @param imageData the current image data
     * @return the configured Tab
     */
    public static Tab createTab(QuPathGUI qupath, ImageData<BufferedImage> imageData) {
        Tab tab = new Tab("Probability Metrics");
        tab.setClosable(false);

        VBox content = new VBox(10);
        content.setPadding(new Insets(10));

        // --- Classifier selection row ---
        HBox classifierRow = new HBox(8);
        classifierRow.setAlignment(Pos.CENTER_LEFT);
        Label classifierLabel = new Label("Classifier:");
        classifierLabel.setFont(Font.font("Arial", FontWeight.BOLD, 12));
        TextField classifierPathField = new TextField();
        classifierPathField.setPromptText("Path to classifier JSON file...");
        classifierPathField.setPrefWidth(400);
        HBox.setHgrow(classifierPathField, Priority.ALWAYS);

        Button browseButton = new Button("Browse...");
        Button extractButton = new Button("Extract");
        extractButton.setStyle("-fx-font-weight: bold;");

        classifierRow.getChildren().addAll(classifierLabel, classifierPathField, browseButton, extractButton);

        // --- Status label ---
        Label statusLabel = new Label("Ready - select a classifier file to begin. "
                + "Uses cell objects and full class names; the Split and All Detections options do not apply here.");
        statusLabel.setStyle("-fx-text-fill: #666;");

        // --- Results area (initially empty) ---
        VBox resultsArea = new VBox(10);
        resultsArea.setPadding(new Insets(5, 0, 0, 0));
        ScrollPane resultsScroll = new ScrollPane(resultsArea);
        resultsScroll.setFitToWidth(true);
        VBox.setVgrow(resultsScroll, Priority.ALWAYS);

        // --- Export button (initially disabled) ---
        HBox bottomRow = new HBox(10);
        bottomRow.setAlignment(Pos.CENTER_RIGHT);
        bottomRow.setPadding(new Insets(5, 0, 0, 0));
        Button exportButton = new Button("Export CSV...");
        exportButton.setDisable(true);
        bottomRow.getChildren().add(exportButton);

        content.getChildren().addAll(classifierRow, statusLabel, new Separator(),
                resultsScroll, new Separator(), bottomRow);

        // State holders for export
        final ProbabilityMetricsResult[] metricsHolder = new ProbabilityMetricsResult[1];
        final String[] classifierNameHolder = new String[1];

        // --- Browse action ---
        browseButton.setOnAction(e -> {
            FileChooser fileChooser = new FileChooser();
            fileChooser.setTitle("Select Classifier");
            fileChooser.getExtensionFilters().addAll(
                    new FileChooser.ExtensionFilter("Classifier Files", "*.json"),
                    new FileChooser.ExtensionFilter("All Files", "*.*"));

            // Default to project's classifiers directory
            setInitialClassifierDirectory(fileChooser, qupath);

            Stage stage = (Stage) content.getScene().getWindow();
            File file = fileChooser.showOpenDialog(stage);
            if (file != null) {
                classifierPathField.setText(file.getAbsolutePath());
            }
        });

        // --- Extract action ---
        extractButton.setOnAction(e -> {
            String pathText = classifierPathField.getText();
            if (pathText == null || pathText.isBlank()) {
                showAlert(Alert.AlertType.WARNING, "No Classifier",
                        "Please select a classifier file first.");
                return;
            }

            Path classifierPath = Path.of(pathText.trim());
            if (!classifierPath.toFile().exists()) {
                showAlert(Alert.AlertType.WARNING, "File Not Found",
                        "The specified classifier file does not exist:\n" + pathText);
                return;
            }

            // Disable controls during extraction
            extractButton.setDisable(true);
            browseButton.setDisable(true);
            statusLabel.setText("Extracting probabilities...");
            resultsArea.getChildren().clear();
            exportButton.setDisable(true);

            // Run extraction on background thread
            javafx.concurrent.Task<Void> task = new javafx.concurrent.Task<>() {
                @Override
                protected Void call() {
                    // Step 1: Extract probabilities
                    ProbabilityExtractor.ExtractionResult extractResult =
                            ProbabilityExtractor.extract(classifierPath, imageData, false);

                    if (extractResult instanceof ProbabilityExtractor.ExtractionResult.Failure failure) {
                        Platform.runLater(() -> {
                            statusLabel.setText("Extraction failed.");
                            showAlert(Alert.AlertType.WARNING, "Extraction Failed", failure.message());
                            extractButton.setDisable(false);
                            browseButton.setDisable(false);
                        });
                        return null;
                    }

                    ProbabilityResult probResult =
                            ((ProbabilityExtractor.ExtractionResult.Success) extractResult).result();

                    // Step 2: Build ground truth map
                    List<String> classNames = probResult.classNames();
                    ClassDiscovery discovery = ClassDiscovery.discover(imageData, false, false);
                    List<String> selectedClasses;
                    if (discovery != null && discovery.hasMatchingClasses()) {
                        selectedClasses = discovery.getMatchingClassList();
                    } else {
                        selectedClasses = classNames;
                    }

                    Map<PathObject, String> groundTruth =
                            MultiClassAnalyzer.buildGroundTruthMap(imageData, selectedClasses, false, false);

                    if (groundTruth.isEmpty()) {
                        Platform.runLater(() -> {
                            statusLabel.setText("No ground truth found.");
                            showAlert(Alert.AlertType.INFORMATION, "No Ground Truth",
                                    "No ground truth found. Add ground truth annotations\n" +
                                    "(points or classified regions) with class labels\n" +
                                    "to compute probability metrics.");
                            extractButton.setDisable(false);
                            browseButton.setDisable(false);
                        });
                        return null;
                    }

                    // Step 3: Compute metrics
                    ProbabilityMetricsResult metrics =
                            ProbabilityMetrics.compute(probResult, groundTruth);

                    if (metrics == null) {
                        Platform.runLater(() -> {
                            statusLabel.setText("No objects had both probabilities and ground truth.");
                            showAlert(Alert.AlertType.WARNING, "Insufficient Data",
                                    "No objects had both probabilities and ground truth labels.");
                            extractButton.setDisable(false);
                            browseButton.setDisable(false);
                        });
                        return null;
                    }

                    // Step 4: Display results on FX thread
                    Platform.runLater(() -> {
                        metricsHolder[0] = metrics;
                        classifierNameHolder[0] = probResult.classifierName();
                        populateResults(resultsArea, metrics, probResult);
                        statusLabel.setText(String.format(
                                "Metrics computed: %d objects, %d classes",
                                metrics.numObjects(), metrics.numClasses()));
                        extractButton.setDisable(false);
                        browseButton.setDisable(false);
                        exportButton.setDisable(false);
                    });

                    return null;
                }
            };

            task.setOnFailed(ev -> {
                extractButton.setDisable(false);
                browseButton.setDisable(false);
                statusLabel.setText("Extraction failed unexpectedly.");
                logger.error("Probability extraction task failed", task.getException());
            });

            Thread thread = new Thread(task);
            thread.setDaemon(true);
            thread.start();
        });

        // --- Export action ---
        exportButton.setOnAction(e -> {
            if (metricsHolder[0] == null) return;

            FileChooser fileChooser = new FileChooser();
            fileChooser.setTitle("Export Probability Metrics");
            fileChooser.getExtensionFilters().add(
                    new FileChooser.ExtensionFilter("CSV Files", "*.csv"));

            String imageName = getImageName(qupath, imageData);
            fileChooser.setInitialFileName(ProbabilityCSVExporter.generateFilename(imageName));

            setInitialProjectDirectory(fileChooser, qupath);

            Stage stage = (Stage) content.getScene().getWindow();
            File file = fileChooser.showSaveDialog(stage);
            if (file != null) {
                boolean success = ProbabilityCSVExporter.exportToCSV(
                        metricsHolder[0], file, imageName, classifierNameHolder[0]);
                if (success) {
                    statusLabel.setText("Exported to " + file.getName());
                } else {
                    showAlert(Alert.AlertType.ERROR, "Export Failed",
                            "Failed to export CSV. Check log for details.");
                }
            }
        });

        tab.setContent(content);
        return tab;
    }

    /**
     * Populates the results area with computed metrics.
     */
    private static void populateResults(VBox resultsArea, ProbabilityMetricsResult metrics,
                                         ProbabilityResult probResult) {
        resultsArea.getChildren().clear();

        // --- Overall Metrics ---
        Label overallHeader = createHeader("Overall Metrics");
        resultsArea.getChildren().add(overallHeader);

        GridPane overallGrid = new GridPane();
        overallGrid.setHgap(15);
        overallGrid.setVgap(5);
        overallGrid.setPadding(new Insets(5, 0, 10, 10));

        addMetricToGrid(overallGrid, 0, "Log-Loss:", String.format("%.4f", metrics.logLoss()),
                "Cross-entropy loss. Lower is better.\nPenalizes confident wrong predictions.\n0 = perfect confidence on correct class.");
        addMetricToGrid(overallGrid, 1, "Brier Score:", String.format("%.4f", metrics.brierScore()),
                "Mean squared error of probability estimates. Lower is better.\nRange [0, 2]. 0 = perfect predictions.");
        addMetricToGrid(overallGrid, 2, "Macro AUC-ROC:", formatMetric(metrics.macroAucRoc()),
                "Average area under the ROC curve across all classes (one-vs-rest).\nHigher is better. Range [0, 1]. 0.5 = random, 1.0 = perfect.\nMeasures ability to discriminate between classes.\nN/A if any class has no positive or no negative objects.");
        addMetricToGrid(overallGrid, 3, "Macro PR-AUC:", formatMetric(metrics.macroPrAuc()),
                "Mean over classes of average precision\n(area under the precision-recall curve).\nHigher is better. More informative than AUC-ROC for imbalanced classes.\nN/A if any class has no positive or no negative objects.");

        resultsArea.getChildren().add(overallGrid);
        resultsArea.getChildren().add(new Separator());

        // --- Per-Class AUC Metrics ---
        Label perClassHeader = createHeader("Per-Class Metrics");
        resultsArea.getChildren().add(perClassHeader);

        GridPane perClassGrid = new GridPane();
        perClassGrid.setHgap(12);
        perClassGrid.setVgap(3);
        perClassGrid.setPadding(new Insets(5, 0, 10, 10));

        // Column headers
        perClassGrid.add(createBoldLabel("Class"), 0, 0);
        perClassGrid.add(createBoldLabel("AUC-ROC"), 1, 0);
        perClassGrid.add(createBoldLabel("PR-AUC"), 2, 0);

        int row = 1;
        for (var entry : metrics.aucRoc().entrySet()) {
            String className = entry.getKey();
            double roc = entry.getValue();
            double pr = metrics.prAuc().getOrDefault(className, Double.NaN);

            Label nameLabel = new Label(className);
            nameLabel.setMaxWidth(150);
            Label rocLabel = new Label(formatMetric(roc));
            rocLabel.setStyle("-fx-font-weight: bold;");
            Label prLabel = new Label(formatMetric(pr));
            prLabel.setStyle("-fx-font-weight: bold;");

            perClassGrid.add(nameLabel, 0, row);
            perClassGrid.add(rocLabel, 1, row);
            perClassGrid.add(prLabel, 2, row);
            row++;
        }

        resultsArea.getChildren().add(perClassGrid);
        resultsArea.getChildren().add(new Separator());

        // --- Calibration Data ---
        Label calibHeader = createHeader("Calibration");
        resultsArea.getChildren().add(calibHeader);

        Label calibExplanation = new Label(
                "Shows predicted probability vs. actual frequency per bin.\n" +
                "Well-calibrated classifiers have predicted close to actual in each bin.");
        calibExplanation.setWrapText(true);
        calibExplanation.setStyle("-fx-text-fill: #666; -fx-font-style: italic; -fx-font-size: 11px;");
        resultsArea.getChildren().add(calibExplanation);

        for (var entry : metrics.calibration().entrySet()) {
            String className = entry.getKey();
            List<CalibrationBin> bins = entry.getValue();

            TitledPane classPane = createCalibrationPane(className, bins);
            resultsArea.getChildren().add(classPane);
        }
    }

    /**
     * Creates a collapsible TitledPane for one class's calibration data.
     */
    private static TitledPane createCalibrationPane(String className, List<CalibrationBin> bins) {
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(2);
        grid.setPadding(new Insets(5));

        // Headers
        grid.add(createBoldLabel("Bin"), 0, 0);
        grid.add(createBoldLabel("Predicted"), 1, 0);
        grid.add(createBoldLabel("Actual"), 2, 0);
        grid.add(createBoldLabel("Count"), 3, 0);

        int row = 1;
        for (CalibrationBin bin : bins) {
            if (bin.count() == 0) continue; // Skip empty bins

            Label binLabel = new Label(String.format("%.1f-%.1f", bin.lowerBound(), bin.upperBound()));
            Label predLabel = new Label(String.format("%.3f", bin.avgPredicted()));
            Label actualLabel = new Label(String.format("%.3f", bin.actualFraction()));
            Label countLabel = new Label(String.valueOf(bin.count()));

            // Highlight miscalibrated bins
            if (bin.calibrationError() > 0.1 && bin.count() >= 5) {
                String warnStyle = "-fx-text-fill: #cc6600;";
                predLabel.setStyle(warnStyle);
                actualLabel.setStyle(warnStyle);
            }

            grid.add(binLabel, 0, row);
            grid.add(predLabel, 1, row);
            grid.add(actualLabel, 2, row);
            grid.add(countLabel, 3, row);
            row++;
        }

        TitledPane pane = new TitledPane(className, grid);
        pane.setExpanded(false);
        return pane;
    }

    /**
     * Adds a labeled metric value to a GridPane with a tooltip.
     */
    private static void addMetricToGrid(GridPane grid, int row, String name, String value, String tooltip) {
        Label nameLabel = new Label(name);
        nameLabel.setMinWidth(110);
        nameLabel.setTooltip(new Tooltip(tooltip));
        Label valueLabel = new Label(value);
        valueLabel.setStyle("-fx-font-weight: bold;");
        grid.add(nameLabel, 0, row);
        grid.add(valueLabel, 1, row);
    }

    private static Label createHeader(String text) {
        Label label = new Label(text);
        label.setFont(Font.font("Arial", FontWeight.BOLD, 14));
        label.setPadding(new Insets(5, 0, 0, 0));
        return label;
    }

    private static Label createBoldLabel(String text) {
        Label label = new Label(text);
        label.setFont(Font.font("Arial", FontWeight.BOLD, 11));
        return label;
    }

    private static String formatMetric(double value) {
        if (Double.isNaN(value)) return "N/A";
        return String.format("%.4f", value);
    }

    /**
     * Sets the initial directory for the classifier file chooser.
     * Defaults to the project's object_classifiers directory if available.
     */
    private static void setInitialClassifierDirectory(FileChooser fileChooser, QuPathGUI qupath) {
        var project = qupath.getProject();
        if (project != null) {
            try {
                Path projectPath = project.getPath().getParent();
                Path classifierDir = projectPath.resolve("classifiers").resolve("object_classifiers");
                if (classifierDir.toFile().isDirectory()) {
                    fileChooser.setInitialDirectory(classifierDir.toFile());
                    return;
                }
                // Fall back to project root
                if (projectPath.toFile().isDirectory()) {
                    fileChooser.setInitialDirectory(projectPath.toFile());
                }
            } catch (Exception e) {
                logger.debug("Could not set initial directory from project", e);
            }
        }
    }

    /**
     * Sets the initial directory for export file chooser.
     */
    private static void setInitialProjectDirectory(FileChooser fileChooser, QuPathGUI qupath) {
        var project = qupath.getProject();
        if (project != null) {
            try {
                File dir = project.getPath().getParent().toFile();
                if (dir.isDirectory()) {
                    fileChooser.setInitialDirectory(dir);
                }
            } catch (Exception e) {
                logger.debug("Could not set initial directory", e);
            }
        }
    }

    /**
     * Gets the image name from the project or server.
     */
    private static String getImageName(QuPathGUI qupath, ImageData<BufferedImage> imageData) {
        var project = qupath.getProject();
        if (project != null && imageData != null) {
            var entry = project.getEntry(imageData);
            if (entry != null) {
                return entry.getImageName();
            }
        }
        if (imageData != null && imageData.getServer() != null) {
            var uris = imageData.getServer().getURIs();
            if (!uris.isEmpty()) {
                String path = uris.iterator().next().getPath();
                int lastSlash = path.lastIndexOf('/');
                return lastSlash >= 0 ? path.substring(lastSlash + 1) : path;
            }
        }
        return null;
    }

    private static void showAlert(Alert.AlertType type, String title, String content) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        DialogOwner.own(alert);
        alert.showAndWait();
    }
}
