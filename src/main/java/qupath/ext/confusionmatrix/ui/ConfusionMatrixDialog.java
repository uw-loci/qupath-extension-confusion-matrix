package qupath.ext.confusionmatrix.ui;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.ext.confusionmatrix.analysis.MarkerAnalyzer;
import qupath.ext.confusionmatrix.analysis.MultiClassAnalyzer;
import qupath.ext.confusionmatrix.core.BootstrapAnalyzer;
import qupath.ext.confusionmatrix.core.BootstrapResult;
import qupath.ext.confusionmatrix.core.ClassDiscovery;
import qupath.ext.confusionmatrix.core.MultiClassConfusionMatrix;
import qupath.ext.confusionmatrix.export.CSVExporter;
import qupath.ext.confusionmatrix.preferences.ConfusionMatrixPreferences;
import qupath.ext.confusionmatrix.probability.ProbabilityTabBuilder;
import qupath.lib.gui.QuPathGUI;
import qupath.lib.gui.viewer.QuPathViewer;
import qupath.lib.images.ImageData;
import qupath.lib.objects.PathObject;
import qupath.lib.objects.hierarchy.PathObjectHierarchy;

import java.awt.Desktop;
import java.awt.Shape;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URI;
import java.util.*;

/**
 * Interactive dialog for displaying multi-class confusion matrix analysis.
 * <p>
 * Features:
 * <ul>
 *   <li>N x N confusion matrix with color-coded cells</li>
 *   <li>Class selection via checkboxes</li>
 *   <li>Warnings for mismatched classes</li>
 *   <li>Hover and click interaction with matrix cells</li>
 *   <li>CSV export functionality</li>
 *   <li>Per-class and overall metrics display</li>
 * </ul>
 *
 * @author Michael Nelson
 * @author Kristin Gallik
 */
public class ConfusionMatrixDialog {

    private static final Logger logger = LoggerFactory.getLogger(ConfusionMatrixDialog.class);

    // Layout constants
    private static final double CELL_SIZE = 70.0;
    private static final double HEADER_SIZE = 140.0;  // Space for row labels on left
    private static final double TOP_HEADER_SIZE = 120.0;  // Extra space above matrix for angled column labels
    private static final double MIN_CANVAS_SIZE = 400.0;
    private static final int MAX_CHARS_PER_LINE = 12;  // Max characters per line in wrapped text
    private static final int MAX_LINES = 3;  // Max lines for wrapped text

    // Current state
    private ImageData<BufferedImage> imageData;
    private ClassDiscovery classDiscovery;
    private MultiClassConfusionMatrix currentMatrix;
    // Marker mode (Split classes ticked): one 2 x 2 matrix per marker; currentMatrix is the selected one
    private Map<String, MultiClassConfusionMatrix> markerMatrices = new LinkedHashMap<>();
    private ComboBox<String> markerCombo;
    private HBox markerRow;
    // Marker summary table, shown under the matrix in marker mode
    private final VBox markerSummaryBox = new VBox();
    private List<String> selectedClasses = new ArrayList<>();
    private int[] hoveredCell = null; // [row, col] or null

    // Cell navigation state
    private int[] lastClickedPosition = null; // [actualIndex, predictedIndex]
    private List<PathObject> lastCellList = null;
    private int currentCellIndex = 0;

    // UI components
    private Canvas matrixCanvas;
    private VBox classSelectionBox;
    private VBox warningBox;
    private VBox metricsBox;
    private Label statusLabel;
    private CheckBox splitClassesCheckBox;
    private CheckBox allDetectionsCheckBox;
    private CheckBox verboseLoggingCheckBox;
    private CheckBox bootstrapCheckBox;
    private QuPathGUI qupath;

    // Bootstrap state
    private BootstrapResult bootstrapResult;

    // Timing
    private long analysisStartTime;
    private long lastAnalysisDuration;

    /** Counts background jobs, so a result overtaken by a newer job is dropped. */
    private int jobGeneration;

    /**
     * Shows the confusion matrix dialog for the current image.
     *
     * @param qupath the QuPath instance
     */
    public static void showDialog(QuPathGUI qupath) {
        ImageData<BufferedImage> imageData = qupath.getImageData();
        if (imageData == null) {
            showWarning("No image is currently open. Please open an image with cells and ground truth annotations.");
            return;
        }

        new ConfusionMatrixDialog(qupath, imageData).show();
    }

    private ConfusionMatrixDialog(QuPathGUI qupath, ImageData<BufferedImage> imageData) {
        this.qupath = qupath;
        this.imageData = imageData;
    }

    private void show() {
        Stage stage = new Stage();
        stage.initModality(Modality.NONE);
        stage.setTitle("Confusion Matrix - Multi-Class Analysis");

        // Main layout: horizontal split (classification metrics content)
        BorderPane classificationContent = new BorderPane();
        classificationContent.setPadding(new Insets(10));

        // Left panel: class selection and warnings
        VBox leftPanel = createLeftPanel();
        ScrollPane leftScroll = new ScrollPane(leftPanel);
        leftScroll.setFitToWidth(true);
        leftScroll.setPrefWidth(250);

        // Center: scrollable matrix canvas
        matrixCanvas = new Canvas(MIN_CANVAS_SIZE, MIN_CANVAS_SIZE);
        setupCanvasInteraction();
        markerSummaryBox.setPadding(new Insets(10));
        ScrollPane canvasScroll = new ScrollPane(new VBox(matrixCanvas, markerSummaryBox));
        canvasScroll.setPannable(true);

        markerCombo = new ComboBox<>();
        markerCombo.setTooltip(new Tooltip("Marker whose positive/negative matrix is shown"));
        markerCombo.setOnAction(e -> showSelectedMarker());
        markerRow = new HBox(8, new Label("Marker:"), markerCombo);
        markerRow.setAlignment(Pos.CENTER_LEFT);
        markerRow.setPadding(new Insets(0, 0, 6, 0));
        markerRow.setVisible(false);
        markerRow.setManaged(false);
        VBox.setVgrow(canvasScroll, Priority.ALWAYS);
        VBox canvasBox = new VBox(markerRow, canvasScroll);

        // Right panel: metrics
        metricsBox = new VBox(10);
        metricsBox.setPadding(new Insets(10));
        metricsBox.setMinWidth(260);
        ScrollPane metricsScroll = new ScrollPane(metricsBox);
        metricsScroll.setFitToWidth(true);
        metricsScroll.setMinWidth(280);

        // Combine center and right with draggable divider
        SplitPane centerRight = new SplitPane(canvasBox, metricsScroll);
        centerRight.setDividerPositions(0.65);

        classificationContent.setLeft(leftScroll);
        classificationContent.setCenter(centerRight);

        // Bottom: status and buttons
        VBox bottomBox = createBottomBar(stage);
        classificationContent.setBottom(bottomBox);

        // Discover the classes in the background, then analyze with all matching classes selected
        drawNoDataMessage();
        discoverThenAnalyze(true);

        // Wrap in TabPane with classification tab and probability tab
        Tab classificationTab = new Tab("Classification Metrics", classificationContent);
        classificationTab.setClosable(false);

        Tab probabilityTab = ProbabilityTabBuilder.createTab(qupath, imageData);

        TabPane tabPane = new TabPane(classificationTab, probabilityTab);

        // Clamp dialog size to fit the user's screen (with margin for taskbar/dock)
        Rectangle2D screenBounds = Screen.getPrimary().getVisualBounds();
        double maxWidth = screenBounds.getWidth() * 0.9;
        double maxHeight = screenBounds.getHeight() * 0.9;
        double dialogWidth = Math.min(ConfusionMatrixPreferences.getDialogWidth(), maxWidth);
        double dialogHeight = Math.min(ConfusionMatrixPreferences.getDialogHeight(), maxHeight);

        Scene scene = new Scene(tabPane, dialogWidth, dialogHeight);
        stage.setScene(scene);
        stage.setMaxWidth(screenBounds.getWidth());
        stage.setMaxHeight(screenBounds.getHeight());

        stage.setOnCloseRequest(e -> {
            ConfusionMatrixPreferences.setDialogWidth(stage.getWidth());
            ConfusionMatrixPreferences.setDialogHeight(stage.getHeight());
        });

        stage.show();
        logger.info("Multi-class Confusion Matrix dialog opened");
    }

    /**
     * Creates the left panel with class selection and warnings.
     */
    private VBox createLeftPanel() {
        VBox panel = new VBox(15);
        panel.setPadding(new Insets(10));

        // Header
        Label header = new Label("Class Selection");
        header.setFont(Font.font("Arial", FontWeight.BOLD, 14));

        // Instructions
        Label instructions = new Label("Select classes to include in the matrix.\nOnly classes in both cells and annotations are shown.");
        instructions.setWrapText(true);
        instructions.setStyle("-fx-font-style: italic; -fx-text-fill: #666;");

        // Class selection checkboxes
        classSelectionBox = new VBox(5);
        if (classDiscovery != null && classDiscovery.hasMatchingClasses()) {
            for (String className : classDiscovery.getMatchingClassList()) {
                CheckBox cb = new CheckBox(className);
                cb.setMnemonicParsing(false); // names may contain underscores
                cb.setSelected(true);
                cb.setOnAction(e -> {
                    updateSelectedClasses();
                    runAnalysis();
                });
                classSelectionBox.getChildren().add(cb);
            }
        } else {
            Label noClasses = new Label("No matching classes found");
            noClasses.setStyle("-fx-text-fill: #c00;");
            classSelectionBox.getChildren().add(noClasses);
        }

        // Select All / None buttons
        HBox selectionButtons = new HBox(10);
        Button selectAll = new Button("Select All");
        selectAll.setOnAction(e -> setAllCheckboxes(true));
        Button selectNone = new Button("Select None");
        selectNone.setOnAction(e -> setAllCheckboxes(false));
        selectionButtons.getChildren().addAll(selectAll, selectNone);

        // Warnings section
        Label warningHeader = new Label("Warnings");
        warningHeader.setFont(Font.font("Arial", FontWeight.BOLD, 14));

        warningBox = new VBox(5);
        warningBox.setStyle("-fx-background-color: #fff8e0; -fx-padding: 5; -fx-border-color: #e0c000; -fx-border-radius: 3;");

        panel.getChildren().addAll(header, instructions, classSelectionBox, selectionButtons,
                new Separator(), warningHeader, warningBox);

        return panel;
    }

    /**
     * Creates the bottom button bar.
     */
    private VBox createBottomBar(Stage stage) {
        HBox box = new HBox(10);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(10, 0, 0, 0));

        // Status label
        statusLabel = new Label("Ready");
        statusLabel.setStyle("-fx-text-fill: #666;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Split classifications checkbox
        splitClassesCheckBox = new CheckBox("Split classes");
        splitClassesCheckBox.setSelected(false);
        splitClassesCheckBox.setTooltip(new Tooltip(
                "Score markers separately?\n" +
                "If checked, each part of a composite class (such as FoxP3 in\n" +
                "\"Macrophage: FoxP3\") is scored as its own positive/negative call\n" +
                "on every labeled cell; a part missing from a class counts as negative.\n" +
                "If unchecked, the full class name is used."));
        splitClassesCheckBox.setOnAction(e -> {
            // Re-discover classes with new split setting and refresh
            // Reset selected classes since names will change
            discoverThenAnalyze(true);
        });

        // Apply to all detections checkbox
        allDetectionsCheckBox = new CheckBox("All Detections");
        allDetectionsCheckBox.setSelected(ConfusionMatrixPreferences.isApplyToAllDetections());
        allDetectionsCheckBox.setTooltip(new Tooltip(
                "Apply to all Detections?\n" +
                "All types of detections will be counted, not just\n" +
                "'Cell Objects' which consist of both nuclear and\n" +
                "cell boundary ROIs."));
        allDetectionsCheckBox.setOnAction(e -> {
            // Save preference
            ConfusionMatrixPreferences.setApplyToAllDetections(allDetectionsCheckBox.isSelected());
            // Re-discover classes with new detection setting and refresh
            discoverThenAnalyze(true);
        });

        // Verbose logging checkbox
        verboseLoggingCheckBox = new CheckBox("Verbose");
        verboseLoggingCheckBox.setSelected(false);
        verboseLoggingCheckBox.setTooltip(new Tooltip(
                "Enable verbose logging to console.\n" +
                "When checked, detailed analysis results\n" +
                "will be printed to the QuPath log."));

        // Bootstrap CIs checkbox
        bootstrapCheckBox = new CheckBox("Bootstrap CIs");
        bootstrapCheckBox.setSelected(false);
        bootstrapCheckBox.setTooltip(new Tooltip(
                "Bootstrap confidence intervals: labeled cells are resampled\n" +
                "with replacement (default 1000 iterations, 95% interval).\n" +
                "Cells are treated as independent, so when many cells come\n" +
                "from one annotation or one image the interval is too narrow."));
        bootstrapCheckBox.setOnAction(e -> {
            if (bootstrapCheckBox.isSelected()) {
                runBootstrap();
            } else {
                bootstrapResult = null;
                updateMetrics();
            }
        });

        // Refresh button
        Button refreshButton = new Button("Refresh");
        refreshButton.setOnAction(e -> discoverThenAnalyze(false));

        // Export button
        Button exportButton = new Button("Export CSV...");
        exportButton.setOnAction(e -> exportToCSV(stage));

        // Help link
        Hyperlink helpLink = new Hyperlink("Documentation");
        helpLink.setOnAction(e -> {
            try {
                Desktop.getDesktop().browse(
                        new URI("https://github.com/uw-loci/qupath-extension-confusion-matrix"));
            } catch (Exception ex) {
                logger.error("Error opening GitHub link", ex);
            }
        });

        // Close button
        Button closeButton = new Button("Close");
        closeButton.setOnAction(e -> stage.close());

        box.getChildren().addAll(spacer, splitClassesCheckBox, allDetectionsCheckBox,
                verboseLoggingCheckBox, bootstrapCheckBox, refreshButton, exportButton, helpLink, closeButton);
        VBox bar = new VBox(4, statusLabel, box);
        bar.setPadding(new Insets(10, 0, 0, 0));
        return bar;
    }

    /**
     * Sets up mouse interaction on the canvas.
     */
    private void setupCanvasInteraction() {
        matrixCanvas.setOnMouseMoved((MouseEvent event) -> {
            int[] newHovered = getCellAtPosition(event.getX(), event.getY());

            if (!Arrays.equals(newHovered, hoveredCell)) {
                hoveredCell = newHovered;
                drawMatrix();

                if (hoveredCell != null) {
                    matrixCanvas.setCursor(Cursor.HAND);
                } else {
                    matrixCanvas.setCursor(Cursor.DEFAULT);
                }
            }
        });

        matrixCanvas.setOnMouseClicked((MouseEvent event) -> {
            int[] clicked = getCellAtPosition(event.getX(), event.getY());

            if (clicked != null && currentMatrix != null) {
                selectCellsForPosition(clicked[0], clicked[1]);
            }
        });

        matrixCanvas.setOnMouseExited((MouseEvent event) -> {
            if (hoveredCell != null) {
                hoveredCell = null;
                drawMatrix();
                matrixCanvas.setCursor(Cursor.DEFAULT);
            }
        });
    }

    /**
     * Updates the list of selected classes from checkboxes.
     */
    private void updateSelectedClasses() {
        selectedClasses.clear();
        for (var node : classSelectionBox.getChildren()) {
            if (node instanceof CheckBox cb && cb.isSelected()) {
                selectedClasses.add(cb.getText());
            }
        }
    }

    /**
     * Sets all checkboxes to checked or unchecked.
     */
    private void setAllCheckboxes(boolean selected) {
        for (var node : classSelectionBox.getChildren()) {
            if (node instanceof CheckBox cb) {
                cb.setSelected(selected);
            }
        }
        updateSelectedClasses();
        runAnalysis();
    }

    /**
     * Rebuilds the class selection checkboxes.
     */
    private void rebuildClassSelection() {
        classSelectionBox.getChildren().clear();

        if (classDiscovery != null && classDiscovery.hasMatchingClasses()) {
            for (String className : classDiscovery.getMatchingClassList()) {
                CheckBox cb = new CheckBox(className);
                cb.setMnemonicParsing(false); // names may contain underscores
                cb.setSelected(selectedClasses.contains(className));
                cb.setOnAction(e -> {
                    updateSelectedClasses();
                    runAnalysis();
                });
                classSelectionBox.getChildren().add(cb);
            }
        } else {
            Label noClasses = new Label("No matching classes found");
            noClasses.setStyle("-fx-text-fill: #c00;");
            classSelectionBox.getChildren().add(noClasses);
        }
    }

    /**
     * Updates the warnings panel.
     */
    private void updateWarnings() {
        warningBox.getChildren().clear();

        if (classDiscovery == null) {
            return;
        }

        boolean hasWarnings = false;
        int minSamplesThreshold = 30;

        // CLASS IMBALANCE WARNING (most important - from Metrics Reloaded)
        if (currentMatrix != null && currentMatrix.hasClassImbalance()) {
            hasWarnings = true;
            Label label = new Label("\u26A0 Class Imbalance Detected");
            label.setWrapText(true);
            label.setMaxWidth(200);
            label.setStyle("-fx-font-weight: bold; -fx-text-fill: #cc3300;");
            warningBox.getChildren().add(label);

            String message = String.format(
                    "Imbalance ratio: %.1f:1 (max/min class size). " +
                    "Overall Accuracy may be misleading. Use Balanced Accuracy, MCC, or per-class metrics instead.",
                    currentMatrix.getClassImbalanceRatio());
            Label detail = new Label(message);
            detail.setWrapText(true);
            detail.setMaxWidth(200);
            detail.setStyle("-fx-text-fill: #cc3300; -fx-font-size: 10px;");
            warningBox.getChildren().add(detail);
        }

        // SMALL SAMPLE SIZE WARNING
        if (currentMatrix != null && currentMatrix.hasSmallSampleClass(minSamplesThreshold)) {
            if (hasWarnings) {
                warningBox.getChildren().add(new Separator());
            }
            hasWarnings = true;

            Label label = new Label("\u26A0 Small Sample Size");
            label.setWrapText(true);
            label.setMaxWidth(200);
            label.setStyle("-fx-font-weight: bold; -fx-text-fill: #cc6600;");
            warningBox.getChildren().add(label);

            Label detail = new Label("Some classes have <30 samples. Metrics may be unreliable:");
            detail.setWrapText(true);
            detail.setMaxWidth(200);
            detail.setStyle("-fx-text-fill: #cc6600; -fx-font-size: 10px;");
            warningBox.getChildren().add(detail);

            for (String cls : currentMatrix.getSmallSampleClasses(minSamplesThreshold)) {
                Label item = new Label("  - " + cls);
                item.setWrapText(true);
                item.setMaxWidth(200);
                item.setStyle("-fx-text-fill: #cc6600; -fx-font-size: 10px;");
                warningBox.getChildren().add(item);
            }
        }

        // None/Ignore* consolidation note
        if (classDiscovery.hasNoneClassConsolidation() && classDiscovery.getMatchingClasses().contains(ClassDiscovery.NONE_CLASS)) {
            if (hasWarnings) {
                warningBox.getChildren().add(new Separator());
            }
            hasWarnings = true;
            Label label = new Label("\u2139 'None' class consolidation");
            label.setWrapText(true);
            label.setMaxWidth(200);
            label.setStyle("-fx-font-weight: bold; -fx-text-fill: #0066cc;");
            warningBox.getChildren().add(label);

            String message;
            if (classDiscovery.hasNullAndIgnoreConsolidation()) {
                message = "Unclassified (null) objects and classes starting with 'Ignore' are counted as 'None'.";
            } else if (classDiscovery.hasIgnoreClassifications()) {
                message = "Classes starting with 'Ignore' are counted as 'None'.";
            } else {
                message = "Unclassified (null) objects shown as 'None'.";
            }
            Label detail = new Label(message);
            detail.setWrapText(true);
            detail.setMaxWidth(200);
            detail.setStyle("-fx-text-fill: #0066cc; -fx-font-size: 10px;");
            warningBox.getChildren().add(detail);
        }

        // Cell-only classes
        if (!classDiscovery.getCellOnlyClasses().isEmpty()) {
            if (hasWarnings) {
                warningBox.getChildren().add(new Separator());
            }
            hasWarnings = true;
            Label label = new Label("Classes only in cells (no ground truth):");
            label.setWrapText(true);
            label.setMaxWidth(200);
            label.setStyle("-fx-font-weight: bold; -fx-text-fill: #996600;");
            warningBox.getChildren().add(label);

            for (String cls : classDiscovery.getCellOnlyClasses()) {
                Label item = new Label("  - " + cls);
                item.setWrapText(true);
                item.setMaxWidth(200);
                item.setStyle("-fx-text-fill: #996600;");
                warningBox.getChildren().add(item);
            }

            // Add explanation that these classes will be included if they contain labeled cells
            Label explanation = new Label("Note: These classes will be automatically " +
                    "included in the matrix if any labeled cells have these predictions.");
            explanation.setWrapText(true);
            explanation.setMaxWidth(200);
            explanation.setStyle("-fx-text-fill: #666666; -fx-font-size: 10px; -fx-font-style: italic;");
            warningBox.getChildren().add(explanation);
        }

        // Ground-truth-only classes
        if (!classDiscovery.getGroundTruthOnlyClasses().isEmpty()) {
            if (hasWarnings) {
                warningBox.getChildren().add(new Separator());
            }
            hasWarnings = true;

            Label label = new Label("Classes only in annotations (no predictions):");
            label.setWrapText(true);
            label.setMaxWidth(200);
            label.setStyle("-fx-font-weight: bold; -fx-text-fill: #996600;");
            warningBox.getChildren().add(label);

            for (String cls : classDiscovery.getGroundTruthOnlyClasses()) {
                Label item = new Label("  - " + cls);
                item.setWrapText(true);
                item.setMaxWidth(200);
                item.setStyle("-fx-text-fill: #996600;");
                warningBox.getChildren().add(item);
            }
        }

        if (!hasWarnings) {
            Label allGood = new Label("All classes match between cells and annotations.");
            allGood.setWrapText(true);
            allGood.setMaxWidth(200);
            allGood.setStyle("-fx-text-fill: #060;");
            warningBox.getChildren().add(allGood);
            warningBox.setStyle("-fx-background-color: #e8f8e8; -fx-padding: 5; -fx-border-color: #0a0; -fx-border-radius: 3;");
        } else {
            warningBox.setStyle("-fx-background-color: #fff8e0; -fx-padding: 5; -fx-border-color: #e0c000; -fx-border-radius: 3;");
        }
    }

    /**
     * Runs work on a daemon thread and hands its result to the JavaFX thread, unless a newer
     * job was started in the meantime.
     *
     * @param what name of the work for the log and the status line
     * @param work the work; must not touch the scene graph
     * @param done receives the result on the JavaFX thread
     * @param <T> the result type
     */
    private <T> void runJob(String what, java.util.concurrent.Callable<T> work, java.util.function.Consumer<T> done) {
        int generation = ++jobGeneration;
        Thread thread = new Thread(() -> {
            T result;
            try {
                result = work.call();
            } catch (Throwable t) {
                logger.error("{} failed: {}", what, t.getMessage(), t);
                Platform.runLater(() -> {
                    if (generation == jobGeneration) {
                        statusLabel.setText(what + " failed: " + t.getMessage());
                    }
                });
                return;
            }
            Platform.runLater(() -> {
                if (generation == jobGeneration) {
                    done.accept(result);
                }
            });
        }, "confusion-matrix-" + what.toLowerCase(Locale.ROOT).replace(' ', '-'));
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Discovers the classes of the image in the background for the current Split classes and
     * All Detections choices, then rebuilds the class list and runs the analysis.
     *
     * @param resetSelection true to select every matching class, false to keep the selection
     */
    private void discoverThenAnalyze(boolean resetSelection) {
        boolean split = splitClassesCheckBox != null && splitClassesCheckBox.isSelected();
        boolean useAllDetections = allDetectionsCheckBox != null && allDetectionsCheckBox.isSelected();
        statusLabel.setText("Discovering classes...");
        runJob("Class discovery", () -> ClassDiscovery.discover(imageData, split, useAllDetections), discovery -> {
            classDiscovery = discovery;
            if (resetSelection) {
                selectedClasses = new ArrayList<>(discovery.getMatchingClassList());
            }
            rebuildClassSelection();
            updateWarnings();
            runAnalysis();
        });
    }

    /** What one analysis produced: per-marker matrices in marker mode, otherwise one matrix. */
    private record AnalysisOutput(Map<String, MultiClassConfusionMatrix> markerMatrices, MultiClassConfusionMatrix matrix) {}

    /**
     * Runs the analysis in the background and updates the display when it returns.
     */
    private void runAnalysis() {
        if (selectedClasses.isEmpty()) {
            jobGeneration++;
            currentMatrix = null;
            drawNoDataMessage();
            updateMetrics();
            statusLabel.setText("No classes selected");
            return;
        }

        // Start timing
        analysisStartTime = System.currentTimeMillis();
        statusLabel.setText("Analyzing...");

        boolean useAllDetections = allDetectionsCheckBox != null && allDetectionsCheckBox.isSelected();
        boolean markerMode = isMarkerMode();
        List<String> classes = new ArrayList<>(selectedClasses);
        runJob("Analysis", () -> {
            if (markerMode) {
                List<String> markers = new ArrayList<>(classes);
                markers.remove(ClassDiscovery.NONE_CLASS);
                return new AnalysisOutput(MarkerAnalyzer.analyze(imageData, markers, useAllDetections), null);
            }
            return new AnalysisOutput(null, new MultiClassAnalyzer(classes, useAllDetections).analyze(imageData));
        }, output -> showAnalysis(output, markerMode));
    }

    /**
     * Shows the result of an analysis.
     *
     * @param output what the analysis produced
     * @param markerMode whether it scored markers separately
     */
    private void showAnalysis(AnalysisOutput output, boolean markerMode) {
        if (markerMode) {
            markerMatrices = output.markerMatrices();
            String previous = markerCombo.getValue();
            markerCombo.getItems().setAll(markerMatrices.keySet());
            markerCombo.setValue(markerMatrices.containsKey(previous) ? previous
                    : markerMatrices.keySet().stream().findFirst().orElse(null));
            currentMatrix = markerCombo.getValue() == null ? null : markerMatrices.get(markerCombo.getValue());
        } else {
            markerMatrices = new LinkedHashMap<>();
            currentMatrix = output.matrix();
        }
        markerRow.setVisible(markerMode);
        markerRow.setManaged(markerMode);

        // Calculate duration
        lastAnalysisDuration = System.currentTimeMillis() - analysisStartTime;

        // Clear stale bootstrap results
        bootstrapResult = null;

        if (currentMatrix == null || !currentMatrix.hasLabeledData()) {
            drawNoDataMessage();
            statusLabel.setText("No labeled data found for selected classes");
        } else {
            drawMatrix();
            statusLabel.setText(markerMode
                    ? String.format("Analysis complete: %d markers, %d labeled cells (%d ms)",
                            markerMatrices.size(), currentMatrix.getTotalLabeled(), lastAnalysisDuration)
                    : String.format("Analysis complete: %d classes, %d labeled cells (%d ms)",
                            selectedClasses.size(), currentMatrix.getTotalLabeled(), lastAnalysisDuration));

            // Console summary output when verbose mode enabled
            if (verboseLoggingCheckBox != null && verboseLoggingCheckBox.isSelected()) {
                printConsoleSummary();
            }

            // Re-run bootstrap if enabled
            if (bootstrapCheckBox != null && bootstrapCheckBox.isSelected()) {
                runBootstrap();
            }
        }

        updateMetrics();
    }

    /**
     * @return true when Split classes is ticked and each marker is scored separately
     */
    private boolean isMarkerMode() {
        return splitClassesCheckBox != null && splitClassesCheckBox.isSelected();
    }

    /**
     * Shows the matrix of the marker chosen in the Marker box.
     */
    private void showSelectedMarker() {
        String marker = markerCombo.getValue();
        if (marker == null || !markerMatrices.containsKey(marker)) {
            return;
        }
        currentMatrix = markerMatrices.get(marker);
        bootstrapResult = null;
        drawMatrix();
        updateMetrics();
        if (bootstrapCheckBox != null && bootstrapCheckBox.isSelected()) {
            runBootstrap();
        }
    }

    /**
     * Runs bootstrap analysis on a background thread.
     */
    private void runBootstrap() {
        if (currentMatrix == null || !currentMatrix.hasLabeledData()) {
            statusLabel.setText("No data for bootstrap analysis");
            bootstrapCheckBox.setSelected(false);
            return;
        }

        statusLabel.setText("Computing bootstrap CIs...");
        bootstrapCheckBox.setDisable(true);

        int iterations = ConfusionMatrixPreferences.getBootstrapIterations();
        double confidence = ConfusionMatrixPreferences.getBootstrapConfidence();
        MultiClassConfusionMatrix matrixCopy = currentMatrix;

        javafx.concurrent.Task<BootstrapResult> task = new javafx.concurrent.Task<>() {
            @Override
            protected BootstrapResult call() {
                BootstrapAnalyzer analyzer = new BootstrapAnalyzer(iterations, confidence);
                return analyzer.analyze(matrixCopy);
            }
        };

        task.setOnSucceeded(e -> {
            bootstrapResult = task.getValue();
            bootstrapCheckBox.setDisable(false);
            updateMetrics();
            statusLabel.setText(String.format("Bootstrap complete: %d iterations, %.0f%% CI",
                    iterations, confidence * 100));

            // Re-print console summary if verbose is on
            if (verboseLoggingCheckBox != null && verboseLoggingCheckBox.isSelected()) {
                printConsoleSummary();
            }
        });

        task.setOnFailed(e -> {
            bootstrapCheckBox.setDisable(false);
            statusLabel.setText("Bootstrap failed");
            logger.error("Bootstrap analysis failed", task.getException());
        });

        Thread thread = new Thread(task);
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Formats a metric value with optional bootstrap confidence interval.
     *
     * @param metricKey the bootstrap metric key
     * @param value the metric value measured on the full matrix
     * @return formatted string, e.g. "0.847 (0.812 - 0.879)" or just "0.847"
     */
    private String formatMetricWithCI(String metricKey, double value) {
        if (bootstrapResult != null && bootstrapResult.hasMetric(metricKey)) {
            double[] ci = bootstrapResult.getConfidenceInterval(metricKey);
            if (ci != null) {
                return String.format("%.3f (%.3f - %.3f)", value, ci[0], ci[1]);
            }
        }
        return String.format("%.3f", value);
    }

    /**
     * Prints a detailed summary to the console/log.
     */
    private void printConsoleSummary() {
        if (currentMatrix == null) {
            return;
        }

        StringBuilder sb = new StringBuilder();
        sb.append("\n========== CONFUSION MATRIX ANALYSIS ==========\n");

        // Image info
        String imageName = "Unknown";
        var project = qupath.getProject();
        if (project != null && imageData != null) {
            var entry = project.getEntry(imageData);
            if (entry != null) {
                imageName = entry.getImageName();
            }
        }
        sb.append(String.format("Image: %s\n", imageName));
        sb.append(String.format("Classes: %d\n", currentMatrix.getClassCount()));
        sb.append(String.format("Analysis time: %d ms\n", lastAnalysisDuration));
        sb.append("\n");

        // Overall metrics
        sb.append("--- OVERALL METRICS ---\n");
        sb.append(String.format("Accuracy:          %.4f\n", currentMatrix.getOverallAccuracy()));
        sb.append(String.format("Macro Precision:   %.4f\n", currentMatrix.getMacroPrecision()));
        sb.append(String.format("Macro Recall:      %.4f\n", currentMatrix.getMacroRecall()));
        sb.append(String.format("Macro Specificity: %.4f\n", currentMatrix.getMacroSpecificity()));
        sb.append(String.format("Macro F1:          %.4f\n", currentMatrix.getMacroF1()));
        sb.append("\n");

        // Bootstrap confidence intervals
        if (bootstrapResult != null) {
            sb.append("--- BOOTSTRAP CONFIDENCE INTERVALS ---\n");
            sb.append(String.format(Locale.ROOT, "# %d iterations, %.0f%% CI, resampled %d %s\n",
                    bootstrapResult.getNumIterations(), bootstrapResult.getConfidenceLevel() * 100,
                    bootstrapResult.getResampledUnits(), bootstrapResult.getResamplingUnit()));
            sb.append(String.format("%-20s %10s %12s %10s\n", "Metric", "Median", "CI", "Std Error"));
            for (String metricKey : BootstrapAnalyzer.ALL_METRICS) {
                if (bootstrapResult.hasMetric(metricKey)) {
                    double[] ci = bootstrapResult.getConfidenceInterval(metricKey);
                    String displayName = BootstrapAnalyzer.METRIC_DISPLAY_NAMES.get(metricKey);
                    if (displayName.length() > 20) displayName = displayName.substring(0, 17) + "...";
                    sb.append(String.format("%-20s %10.4f  [%.4f, %.4f] %10.4f\n",
                            displayName,
                            bootstrapResult.getBootstrapMedian(metricKey),
                            ci[0], ci[1],
                            bootstrapResult.getStandardError(metricKey)));
                }
            }
            sb.append("\n");
        }

        // Data summary
        sb.append("--- DATA SUMMARY ---\n");
        sb.append(String.format("Total cells:   %d\n", currentMatrix.getTotalCells()));
        sb.append(String.format("Labeled:       %d\n", currentMatrix.getTotalLabeled()));
        sb.append(String.format("Unlabeled:     %d\n", currentMatrix.getTotalUnlabeled()));
        sb.append(String.format("Coverage:      %.1f%%\n", currentMatrix.getCoverage()));
        sb.append("\n");

        // Per-class metrics
        sb.append("--- PER-CLASS METRICS ---\n");
        sb.append(String.format("%-20s %8s %8s %8s %8s %8s\n", "Class", "P", "R", "S", "F1", "Support"));
        List<String> classNames = currentMatrix.getClassNames();
        for (int i = 0; i < classNames.size(); i++) {
            String name = classNames.get(i);
            if (name.length() > 20) {
                name = name.substring(0, 17) + "...";
            }
            sb.append(String.format("%-20s %8.4f %8.4f %8.4f %8.4f %8d\n",
                    name,
                    currentMatrix.getPrecision(i),
                    currentMatrix.getRecall(i),
                    currentMatrix.getSpecificity(i),
                    currentMatrix.getF1Score(i),
                    currentMatrix.getActualTotal(i)));
        }
        sb.append("\n");

        // Confusion matrix
        sb.append("--- CONFUSION MATRIX ---\n");
        sb.append("(Rows = Actual, Columns = Predicted)\n");

        // Print header row with abbreviated class names
        sb.append(String.format("%-12s", ""));
        for (String className : classNames) {
            String abbrev = className.length() > 10 ? className.substring(0, 8) + ".." : className;
            sb.append(String.format(" %10s", abbrev));
        }
        sb.append("\n");

        // Print each row
        for (int i = 0; i < classNames.size(); i++) {
            String rowName = classNames.get(i);
            if (rowName.length() > 12) {
                rowName = rowName.substring(0, 10) + "..";
            }
            sb.append(String.format("%-12s", rowName));
            for (int j = 0; j < classNames.size(); j++) {
                sb.append(String.format(" %10d", currentMatrix.getCount(i, j)));
            }
            sb.append("\n");
        }

        sb.append("================================================\n");

        logger.info(sb.toString());
    }

    /**
     * Draws the N x N confusion matrix on the canvas.
     */
    private void drawMatrix() {
        if (currentMatrix == null) {
            drawNoDataMessage();
            return;
        }

        int n = currentMatrix.getClassCount();
        List<String> classNames = currentMatrix.getClassNames();

        // Calculate the vertical start position for the matrix (after title and column headers)
        double matrixTop = TOP_HEADER_SIZE + 60;  // Space for title + "Predicted" label + angled column names

        // Calculate canvas size
        double canvasWidth = HEADER_SIZE + n * CELL_SIZE + 20;
        double canvasHeight = matrixTop + n * CELL_SIZE + 40;
        matrixCanvas.setWidth(Math.max(canvasWidth, MIN_CANVAS_SIZE));
        matrixCanvas.setHeight(Math.max(canvasHeight, MIN_CANVAS_SIZE));

        GraphicsContext gc = matrixCanvas.getGraphicsContext2D();

        // Clear canvas
        gc.clearRect(0, 0, matrixCanvas.getWidth(), matrixCanvas.getHeight());
        gc.setFill(Color.WHITE);
        gc.fillRect(0, 0, matrixCanvas.getWidth(), matrixCanvas.getHeight());

        // Title
        gc.setFont(Font.font("Arial", FontWeight.BOLD, 16));
        gc.setFill(Color.BLACK);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.fillText("Confusion Matrix (" + n + " classes)", HEADER_SIZE + n * CELL_SIZE / 2, 25);

        // "Predicted" axis label
        gc.setFont(Font.font("Arial", FontWeight.BOLD, 12));
        gc.fillText("Predicted", HEADER_SIZE + n * CELL_SIZE / 2, 45);

        // Vertical "Actual" label
        gc.save();
        gc.translate(20, matrixTop + n * CELL_SIZE / 2);
        gc.rotate(-90);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.fillText("Actual (Ground Truth)", 0, 0);
        gc.restore();

        // Column headers (predicted class names) - angled wrapped text above the matrix
        gc.setFont(Font.font("Arial", FontWeight.NORMAL, 10));
        gc.setFill(Color.BLACK);
        double lineHeight = 12;
        for (int j = 0; j < n; j++) {
            List<String> lines = wrapText(classNames.get(j), MAX_CHARS_PER_LINE, MAX_LINES);
            gc.save();
            // Position at top of matrix cell, then draw text going up-left at -45 degrees
            gc.translate(HEADER_SIZE + j * CELL_SIZE + CELL_SIZE / 2, matrixTop - 8);
            gc.rotate(-45);
            gc.setTextAlign(TextAlignment.LEFT);  // Text extends away from matrix
            // Draw each line, spacing them along the rotated axis
            for (int lineIdx = 0; lineIdx < lines.size(); lineIdx++) {
                // In rotated coordinates, Y moves perpendicular to the text direction
                gc.fillText(lines.get(lineIdx), 0, lineIdx * lineHeight);
            }
            gc.restore();
        }

        // Row headers (actual class names) - wrapped text
        gc.setTextAlign(TextAlignment.RIGHT);
        gc.setFont(Font.font("Arial", FontWeight.NORMAL, 10));
        for (int i = 0; i < n; i++) {
            List<String> lines = wrapText(classNames.get(i), 18, MAX_LINES);
            double totalHeight = lines.size() * lineHeight;
            double startY = matrixTop + i * CELL_SIZE + CELL_SIZE / 2 - totalHeight / 2 + lineHeight / 2;
            for (int lineIdx = 0; lineIdx < lines.size(); lineIdx++) {
                gc.fillText(lines.get(lineIdx), HEADER_SIZE - 8, startY + lineIdx * lineHeight);
            }
        }

        // Draw matrix cells
        int maxVal = currentMatrix.getMaxValue();
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int value = currentMatrix.getCount(i, j);
                boolean isHovered = (hoveredCell != null && hoveredCell[0] == i && hoveredCell[1] == j);
                boolean isDiagonal = (i == j);

                drawCell(gc, HEADER_SIZE + j * CELL_SIZE, matrixTop + i * CELL_SIZE,
                        CELL_SIZE, value, maxVal, isDiagonal, isHovered);
            }
        }

        // Legend
        double legendY = matrixTop + n * CELL_SIZE + 20;
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setFont(Font.font("Arial", FontWeight.NORMAL, 10));
        gc.setFill(Color.GRAY);
        gc.fillText("Diagonal = correct. Click cell to select & navigate; click again to jump to next.", HEADER_SIZE, legendY);
    }

    /**
     * Draws a single cell of the confusion matrix.
     */
    private void drawCell(GraphicsContext gc, double x, double y, double size,
                          int value, int maxVal, boolean isDiagonal, boolean isHovered) {
        double intensity = maxVal > 0 ? (double) value / maxVal : 0;

        // Color based on diagonal vs off-diagonal
        Color cellColor;
        if (isHovered) {
            cellColor = Color.rgb(255, 200, 100); // Orange highlight
        } else if (isDiagonal) {
            // Correct predictions: green/blue scale
            int green = (int) (150 + 100 * intensity);
            int blue = (int) (150 + 100 * intensity);
            cellColor = Color.rgb(100, Math.min(255, green), Math.min(255, blue));
        } else {
            // Misclassifications: red/yellow scale (if any value)
            if (value > 0) {
                int red = (int) (200 + 55 * intensity);
                int green = (int) (200 - 100 * intensity);
                cellColor = Color.rgb(Math.min(255, red), Math.max(100, green), 100);
            } else {
                cellColor = Color.rgb(240, 240, 240); // Light gray for zero
            }
        }

        // Draw cell background
        gc.setFill(cellColor);
        gc.fillRect(x + 1, y + 1, size - 2, size - 2);

        // Draw border
        gc.setStroke(isDiagonal ? Color.rgb(0, 100, 0) : Color.DARKGRAY);
        gc.setLineWidth(isHovered ? 3 : (isDiagonal ? 2 : 1));
        gc.strokeRect(x + 1, y + 1, size - 2, size - 2);

        // Draw value
        gc.setFont(Font.font("Arial", FontWeight.BOLD, value > 999 ? 10 : 14));
        gc.setFill(Color.BLACK);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.fillText(String.valueOf(value), x + size / 2, y + size / 2 + 5);

        gc.setTextAlign(TextAlignment.LEFT);
    }

    /**
     * Draws a message when no data is available.
     */
    private void drawNoDataMessage() {
        GraphicsContext gc = matrixCanvas.getGraphicsContext2D();
        double width = matrixCanvas.getWidth();
        double height = matrixCanvas.getHeight();

        gc.clearRect(0, 0, width, height);
        gc.setFill(Color.WHITE);
        gc.fillRect(0, 0, width, height);

        gc.setTextAlign(TextAlignment.CENTER);
        gc.setFont(Font.font("Arial", FontWeight.BOLD, 16));
        gc.setFill(Color.rgb(150, 50, 50));

        if (classDiscovery == null || !classDiscovery.hasMatchingClasses()) {
            gc.fillText("No Matching Classes Found", width / 2, 100);

            gc.setFont(Font.font("Arial", FontWeight.NORMAL, 12));
            gc.setFill(Color.DARKGRAY);
            gc.fillText("Ground truth annotations and cells must have", width / 2, 140);
            gc.fillText("at least one class in common.", width / 2, 160);

            if (classDiscovery != null) {
                double y = 200;
                gc.setFill(Color.rgb(60, 60, 150));

                if (!classDiscovery.getCellClasses().isEmpty()) {
                    gc.fillText("Cell classes: " + classDiscovery.getCellClasses(), width / 2, y);
                    y += 25;
                }
                if (!classDiscovery.getGroundTruthClasses().isEmpty()) {
                    gc.fillText("Ground truth classes: " + classDiscovery.getGroundTruthClasses(), width / 2, y);
                }
            }
        } else if (selectedClasses.isEmpty()) {
            gc.fillText("No Classes Selected", width / 2, 100);
            gc.setFont(Font.font("Arial", FontWeight.NORMAL, 12));
            gc.setFill(Color.DARKGRAY);
            gc.fillText("Select at least one class from the left panel.", width / 2, 140);
        } else {
            gc.fillText("No Labeled Data Found", width / 2, 100);
            gc.setFont(Font.font("Arial", FontWeight.NORMAL, 12));
            gc.setFill(Color.DARKGRAY);
            gc.fillText("No ground truth annotations were found matching cells", width / 2, 140);
            gc.fillText("for the selected classes.", width / 2, 160);
        }
    }

    /**
     * Updates the metrics panel.
     */
    private void updateMetrics() {
        metricsBox.getChildren().clear();
        markerSummaryBox.getChildren().clear();

        if (currentMatrix == null || !currentMatrix.hasLabeledData()) {
            Label noData = new Label("No data to display");
            noData.setStyle("-fx-text-fill: #666;");
            metricsBox.getChildren().add(noData);
            return;
        }

        if (isMarkerMode() && !markerMatrices.isEmpty()) {
            markerSummaryBox.getChildren().setAll(MarkerSummary.create(markerMatrices));
        } else {
            markerSummaryBox.getChildren().clear();
        }

        // Overall metrics header
        Label overallHeader = new Label(isMarkerMode()
                ? "Overall Metrics: " + markerCombo.getValue()
                : "Overall Metrics");
        overallHeader.setFont(Font.font("Arial", FontWeight.BOLD, 14));
        metricsBox.getChildren().add(overallHeader);

        // Primary recommended metrics (Metrics Reloaded)
        addMetricRowWithTooltip("Balanced Accuracy",
                formatMetricWithCI(BootstrapAnalyzer.BALANCED_ACCURACY, currentMatrix.getBalancedAccuracy()),
                "Balanced Accuracy = average of per-class Recall (sensitivity),\n" +
                "over the classes that have ground truth.\n\n" +
                "Why use it?\n" +
                "- Treats all classes equally regardless of size\n" +
                "- If one class has 1000 samples and another has 10,\n" +
                "  both contribute equally to Balanced Accuracy\n" +
                "- Does not depend on how common each class is\n\n" +
                "Interpretation: 1/N = chance level for N classes\n" +
                "(0.5 for two), 1.0 = perfect");
        addMetricRowWithTooltip("MCC",
                formatMetricWithCI(BootstrapAnalyzer.MCC, currentMatrix.getMatthewsCorrelationCoefficient()),
                "Matthews Correlation Coefficient (multi-class form).\n" +
                "Uses every cell of the confusion matrix.\n\n" +
                "Interpretation:\n" +
                "+1 = perfect, 0 = no better than chance,\n" +
                "below 0 = worse than chance\n" +
                "(the minimum is -1 only for two classes).");
        addMetricRowWithTooltip("Cohen's Kappa",
                formatMetricWithCI(BootstrapAnalyzer.COHENS_KAPPA, currentMatrix.getCohensKappa()),
                "Cohen's Kappa measures agreement corrected for chance.\n\n" +
                "Answers: 'How much better is the classifier than random guessing?'\n\n" +
                "Interpretation (Landis & Koch):\n" +
                "< 0.00 = Poor (less than chance)\n" +
                "0.00-0.20 = Slight agreement\n" +
                "0.21-0.40 = Fair agreement\n" +
                "0.41-0.60 = Moderate agreement\n" +
                "0.61-0.80 = Substantial agreement\n" +
                "0.81-1.00 = Almost perfect agreement");

        metricsBox.getChildren().add(new Separator());

        // Macro-averaged metrics
        Label macroHeader = new Label("Macro Averages (unweighted)");
        macroHeader.setFont(Font.font("Arial", FontWeight.BOLD, 12));
        metricsBox.getChildren().add(macroHeader);

        addMetricRowWithTooltip("Macro Precision",
                formatMetricWithCI(BootstrapAnalyzer.MACRO_PRECISION, currentMatrix.getMacroPrecision()),
                "Macro Precision = unweighted average of per-class Precision,\n" +
                "over classes that have ground truth (prediction-only\n" +
                "classes such as None are left out).\n\n" +
                "Precision answers: 'When the classifier predicts class X,\n" +
                "how often is it correct?'\n\n" +
                "Precision = TP / (TP + FP)\n\n" +
                "Low precision means many false positives (false alarms).\n" +
                "Important when false alarms are costly (e.g., unnecessary treatments).");
        addMetricRowWithTooltip("Macro Recall",
                formatMetricWithCI(BootstrapAnalyzer.MACRO_RECALL, currentMatrix.getMacroRecall()),
                "Macro Recall = unweighted average of per-class Recall,\n" +
                "over classes that have ground truth (prediction-only\n" +
                "classes such as None are left out).\n" +
                "(This equals Balanced Accuracy)\n\n" +
                "Recall answers: 'Of all actual class X samples,\n" +
                "how many did the classifier find?'\n\n" +
                "Recall = TP / (TP + FN)\n\n" +
                "Low recall means many false negatives (missed detections).\n" +
                "Critical when missing cases is dangerous (e.g., missed tumors).");
        addMetricRowWithF1Warning("Macro F1",
                formatMetricWithCI(BootstrapAnalyzer.MACRO_F1, currentMatrix.getMacroF1()));

        metricsBox.getChildren().add(new Separator());

        // Overall Accuracy (with warning if imbalanced)
        Label accLabel = new Label("Overall Accuracy");
        Label accValue = new Label(formatMetricWithCI(BootstrapAnalyzer.ACCURACY, currentMatrix.getOverallAccuracy()));
        accValue.setStyle("-fx-font-weight: bold;");
        HBox accRow = new HBox(10, accLabel, accValue);
        accLabel.setMinWidth(120);

        if (currentMatrix.hasClassImbalance()) {
            Label warnIcon = new Label(" [!]");
            warnIcon.setStyle("-fx-text-fill: #cc6600;");
            warnIcon.setTooltip(new Tooltip("Class imbalance detected. Overall Accuracy may be misleading.\nUse Balanced Accuracy instead."));
            accRow.getChildren().add(warnIcon);
        }
        accLabel.setTooltip(new Tooltip(
                "Overall Accuracy = total correct / total predictions\n\n" +
                "The most intuitive metric, BUT can be very misleading!\n\n" +
                "Example of the problem:\n" +
                "If 95% of cells are 'Normal' and 5% are 'Tumor',\n" +
                "a classifier that ALWAYS predicts 'Normal' achieves\n" +
                "95% accuracy while missing ALL tumors!\n\n" +
                "When classes are imbalanced, use Balanced Accuracy,\n" +
                "MCC, or per-class metrics instead."));
        metricsBox.getChildren().add(accRow);

        metricsBox.getChildren().add(new Separator());

        // Per-class metrics header
        Label perClassHeader = new Label("Per-Class Metrics");
        perClassHeader.setFont(Font.font("Arial", FontWeight.BOLD, 14));
        metricsBox.getChildren().add(perClassHeader);

        // Create a mini table for per-class metrics with sample count
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(3);

        // Headers with tooltips
        Label classHeader = createBoldLabel("Class");
        classHeader.setTooltip(new Tooltip("Class name (ground truth classes, plus any predicted class found on a labeled cell)"));
        Label nHeader = createBoldLabel("N");
        nHeader.setTooltip(new Tooltip(
                "N = Sample count (ground truth instances)\n\n" +
                "The number of cells actually belonging to this class\n" +
                "(based on ground truth annotation labels).\n\n" +
                "Important: Classes with N < 30 may have unreliable metrics\n" +
                "(highlighted in orange when detected)."));
        Label pHeader = createBoldLabel("P");
        pHeader.setTooltip(new Tooltip(
                "Precision = TP / (TP + FP)\n\n" +
                "'Of all cells the classifier labeled as this class,\n" +
                "what fraction actually are this class?'\n\n" +
                "Low precision = many false positives (false alarms)\n" +
                "High precision = few false alarms, predictions are trustworthy"));
        Label rHeader = createBoldLabel("R");
        rHeader.setTooltip(new Tooltip(
                "Recall (Sensitivity) = TP / (TP + FN)\n\n" +
                "'Of all cells that actually are this class,\n" +
                "what fraction did the classifier find?'\n\n" +
                "Low recall = many false negatives (missed detections)\n" +
                "High recall = few missed cases, good at finding this class"));

        // F1 header with warning icon
        HBox f1HeaderBox = new HBox(2);
        Label f1Header = createBoldLabel("F1");
        Label f1Warn = new Label("\u26A0");
        f1Warn.setStyle("-fx-text-fill: #cc6600; -fx-font-size: 10px;");
        f1Warn.setTooltip(new Tooltip(
                "F1 is the harmonic mean of Precision and Recall, weighting them equally.\n" +
                "This implicitly assumes false positives (FP) and false negatives (FN)\n" +
                "have equal cost - which is often NOT true in pathology.\n\n" +
                "Example: If detecting rare tumor cells:\n" +
                "- Missing a tumor cell (FN) could mean missed diagnosis\n" +
                "- A false alarm (FP) just means extra review\n" +
                "-> FN is far more costly, so Recall matters more than F1\n\n" +
                "Guidance:\n" +
                "- Critical/rare cells: prioritize Recall (catch all positives)\n" +
                "- Abundant cells where FP are costly: prioritize Precision"));
        f1HeaderBox.getChildren().addAll(f1Header, f1Warn);

        grid.add(classHeader, 0, 0);
        grid.add(nHeader, 1, 0);
        grid.add(pHeader, 2, 0);
        grid.add(rHeader, 3, 0);
        grid.add(f1HeaderBox, 4, 0);

        List<String> classNames = currentMatrix.getClassNames();
        int minSamplesThreshold = 30;

        for (int i = 0; i < classNames.size(); i++) {
            String fullName = classNames.get(i);
            String displayName = truncateName(fullName, 10);
            Label nameLabel = new Label(displayName);
            nameLabel.setMaxWidth(80);
            if (!displayName.equals(fullName)) {
                nameLabel.setTooltip(new Tooltip(fullName));
            }

            int sampleCount = currentMatrix.getActualTotal(i);
            Label nLabel = new Label(String.valueOf(sampleCount));
            Label pLabel = new Label(String.format("%.2f", currentMatrix.getPrecision(i)));
            Label rLabel = new Label(String.format("%.2f", currentMatrix.getRecall(i)));
            Label f1Label = new Label(String.format("%.2f", currentMatrix.getF1Score(i)));

            // Highlight small sample classes
            if (sampleCount < minSamplesThreshold && sampleCount > 0) {
                String warnStyle = "-fx-text-fill: #cc6600;";
                nLabel.setStyle(warnStyle);
                nLabel.setTooltip(new Tooltip("Small sample size (<30). Metrics may be unreliable."));
            }

            grid.add(nameLabel, 0, i + 1);
            grid.add(nLabel, 1, i + 1);
            grid.add(pLabel, 2, i + 1);
            grid.add(rLabel, 3, i + 1);
            grid.add(f1Label, 4, i + 1);
        }

        metricsBox.getChildren().add(grid);

        metricsBox.getChildren().add(new Separator());

        // Data summary header
        Label summaryHeader = new Label("Data Summary");
        summaryHeader.setFont(Font.font("Arial", FontWeight.BOLD, 14));
        metricsBox.getChildren().add(summaryHeader);

        addMetricRow("Total Cells", String.valueOf(currentMatrix.getTotalCells()));
        addMetricRow("Labeled", String.valueOf(currentMatrix.getTotalLabeled()));
        addMetricRow("Coverage", String.format("%.1f%%", currentMatrix.getCoverage()));

        if (currentMatrix.hasClassImbalance()) {
            addMetricRow("Imbalance Ratio", String.format("%.1f:1", currentMatrix.getClassImbalanceRatio()));
        }
    }

    /**
     * Adds a metric row with a tooltip explanation.
     */
    private void addMetricRowWithTooltip(String name, String value, String tooltipText) {
        HBox row = new HBox(10);
        Label nameLabel = new Label(name + ":");
        nameLabel.setMinWidth(120);
        nameLabel.setTooltip(new Tooltip(tooltipText));
        Label valueLabel = new Label(value);
        valueLabel.setStyle("-fx-font-weight: bold;");
        row.getChildren().addAll(nameLabel, valueLabel);
        metricsBox.getChildren().add(row);
    }

    /**
     * Adds an F1 metric row with a warning icon about equal FP/FN cost assumption.
     */
    private void addMetricRowWithF1Warning(String name, String value) {
        HBox row = new HBox(5);
        Label nameLabel = new Label(name + ":");
        nameLabel.setMinWidth(120);
        String f1Tooltip =
                "F1 is the harmonic mean of Precision and Recall, weighting them equally.\n" +
                "This implicitly assumes false positives (FP) and false negatives (FN)\n" +
                "have equal cost - which is often NOT true in pathology.\n\n" +
                "Example: If detecting rare tumor cells:\n" +
                "- Missing a tumor cell (FN) could mean missed diagnosis\n" +
                "- A false alarm (FP) just means extra review\n" +
                "-> FN is far more costly, so Recall matters more than F1\n\n" +
                "Guidance:\n" +
                "- Critical/rare cells: prioritize Recall (catch all positives)\n" +
                "- Abundant cells where FP are costly: prioritize Precision";
        nameLabel.setTooltip(new Tooltip(f1Tooltip));
        Label valueLabel = new Label(value);
        valueLabel.setStyle("-fx-font-weight: bold;");
        Label warnIcon = new Label("\u26A0");
        warnIcon.setStyle("-fx-text-fill: #cc6600;");
        warnIcon.setTooltip(new Tooltip(f1Tooltip));
        row.getChildren().addAll(nameLabel, valueLabel, warnIcon);
        metricsBox.getChildren().add(row);
    }

    private void addMetricRow(String name, String value) {
        HBox row = new HBox(10);
        Label nameLabel = new Label(name + ":");
        nameLabel.setMinWidth(100);
        Label valueLabel = new Label(value);
        valueLabel.setStyle("-fx-font-weight: bold;");
        row.getChildren().addAll(nameLabel, valueLabel);
        metricsBox.getChildren().add(row);
    }

    private Label createBoldLabel(String text) {
        Label label = new Label(text);
        label.setFont(Font.font("Arial", FontWeight.BOLD, 11));
        return label;
    }

    /**
     * Gets the matrix cell at the given position.
     *
     * @return [row, col] or null if not over a cell
     */
    private int[] getCellAtPosition(double mouseX, double mouseY) {
        if (currentMatrix == null) {
            return null;
        }

        int n = currentMatrix.getClassCount();
        double matrixTop = TOP_HEADER_SIZE + 60;  // Must match drawMatrix()

        double cellX = mouseX - HEADER_SIZE;
        double cellY = mouseY - matrixTop;

        if (cellX >= 0 && cellY >= 0) {
            int col = (int) (cellX / CELL_SIZE);
            int row = (int) (cellY / CELL_SIZE);

            if (row >= 0 && row < n && col >= 0 && col < n) {
                return new int[]{row, col};
            }
        }

        return null;
    }

    /**
     * Selects cells in QuPath for the clicked matrix position and navigates to one.
     * Clicking the same position again will navigate to the next cell not in the current view.
     */
    private void selectCellsForPosition(int actualIndex, int predictedIndex) {
        // Check if this is the same position as before
        boolean samePosition = lastClickedPosition != null &&
                lastClickedPosition[0] == actualIndex &&
                lastClickedPosition[1] == predictedIndex;

        List<PathObject> cells;
        if (samePosition && lastCellList != null) {
            // Use cached list, advance to next cell
            cells = lastCellList;
            currentCellIndex++;
            if (currentCellIndex >= cells.size()) {
                currentCellIndex = 0; // Wrap around
            }
        } else {
            // New position, get fresh cell list
            boolean useAllDetections = allDetectionsCheckBox != null && allDetectionsCheckBox.isSelected();
            cells = MultiClassAnalyzer.getCellsForPosition(
                    imageData, currentMatrix, actualIndex, predictedIndex, useAllDetections);
            lastClickedPosition = new int[]{actualIndex, predictedIndex};
            lastCellList = cells;
            currentCellIndex = 0;
        }

        if (cells.isEmpty()) {
            logger.info("No cells to select for position [{},{}]", actualIndex, predictedIndex);
            statusLabel.setText("No cells in this category");
            return;
        }

        PathObjectHierarchy hierarchy = imageData.getHierarchy();

        // Select all cells in this category
        hierarchy.getSelectionModel().clearSelection();
        hierarchy.getSelectionModel().selectObjects(cells);
        hierarchy.fireHierarchyChangedEvent(hierarchy.getRootObject());

        // Navigate to a cell - try to find one NOT in the current view
        QuPathViewer viewer = qupath.getViewer();
        PathObject targetCell = findCellOutsideView(cells, currentCellIndex, viewer);

        if (targetCell != null) {
            // Center the view on this cell
            double cx = targetCell.getROI().getCentroidX();
            double cy = targetCell.getROI().getCentroidY();
            viewer.setCenterPixelLocation(cx, cy);
        }

        String actualClass = currentMatrix.getClassNames().get(actualIndex);
        String predictedClass = currentMatrix.getClassNames().get(predictedIndex);
        logger.info("Selected {} cells: actual={}, predicted={}", cells.size(), actualClass, predictedClass);
        statusLabel.setText(String.format("Selected %d cells (actual: %s, predicted: %s) - click again to navigate",
                cells.size(), actualClass, predictedClass));
    }

    /**
     * Finds a cell that is not currently visible in the viewer, starting from the given index.
     * If all cells are visible, returns the cell at the starting index.
     *
     * @param cells the list of cells to search
     * @param startIndex the index to start from
     * @param viewer the QuPath viewer
     * @return a cell to navigate to, or null if the list is empty
     */
    private PathObject findCellOutsideView(List<PathObject> cells, int startIndex, QuPathViewer viewer) {
        if (cells.isEmpty()) {
            return null;
        }

        if (viewer == null || !viewer.hasServer()) {
            // No viewer, just return the cell at startIndex
            return cells.get(startIndex % cells.size());
        }

        Shape visibleRegion = viewer.getDisplayedRegionShape();
        if (visibleRegion == null) {
            return cells.get(startIndex % cells.size());
        }

        int size = cells.size();
        int checkedCount = 0;

        // Start from startIndex and look for a cell outside the visible region
        for (int i = 0; i < size; i++) {
            int index = (startIndex + i) % size;
            PathObject cell = cells.get(index);

            if (cell.getROI() != null) {
                double cx = cell.getROI().getCentroidX();
                double cy = cell.getROI().getCentroidY();

                if (!visibleRegion.contains(cx, cy)) {
                    // Found a cell outside the current view
                    currentCellIndex = index;
                    return cell;
                }
            }
            checkedCount++;

            // If we've checked all cells and none are outside, break
            if (checkedCount >= size) {
                break;
            }
        }

        // All cells are visible (or have null ROIs), just return the one at startIndex
        return cells.get(startIndex % size);
    }

    /**
     * Exports the current matrix to CSV.
     */
    private void exportToCSV(Stage parentStage) {
        if (currentMatrix == null) {
            showWarning("No data to export. Run analysis first.");
            return;
        }

        // Get project directory or use home directory
        File initialDir = null;
        var project = qupath.getProject();
        if (project != null) {
            try {
                initialDir = project.getPath().getParent().toFile();
            } catch (Exception e) {
                logger.warn("Could not get project directory", e);
            }
        }

        // Get image name for default filename
        String imageName = null;
        if (project != null && imageData != null) {
            var entry = project.getEntry(imageData);
            if (entry != null) {
                imageName = entry.getImageName();
            }
        }
        // Fallback to server path if no project entry
        if (imageName == null && imageData != null && imageData.getServer() != null) {
            var uris = imageData.getServer().getURIs();
            if (!uris.isEmpty()) {
                String path = uris.iterator().next().getPath();
                int lastSlash = path.lastIndexOf('/');
                imageName = lastSlash >= 0 ? path.substring(lastSlash + 1) : path;
            }
        }

        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Confusion Matrix");
        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        if (initialDir != null && initialDir.isDirectory()) {
            fileChooser.setInitialDirectory(initialDir);
        }

        fileChooser.setInitialFileName(CSVExporter.generateFilename(imageName));

        File file = fileChooser.showSaveDialog(parentStage);
        if (file != null) {
            boolean exported = isMarkerMode()
                    ? CSVExporter.exportMarkersToCSV(markerMatrices, file, imageName)
                    : CSVExporter.exportToCSV(currentMatrix, file, imageName, bootstrapResult);
            if (exported) {
                statusLabel.setText("Exported to " + file.getName());
                logger.info("Exported confusion matrix to {}", file.getAbsolutePath());
            } else {
                showWarning("Failed to export CSV. Check log for details.");
            }
        }
    }

    /**
     * Truncates a string to the specified length.
     */
    private String truncateName(String name, int maxLength) {
        if (name.length() <= maxLength) {
            return name;
        }
        return name.substring(0, maxLength - 2) + "..";
    }

    /**
     * Wraps text into multiple lines, respecting word boundaries when possible.
     *
     * @param text the text to wrap
     * @param maxCharsPerLine maximum characters per line
     * @param maxLines maximum number of lines
     * @return list of wrapped lines
     */
    private List<String> wrapText(String text, int maxCharsPerLine, int maxLines) {
        List<String> lines = new ArrayList<>();

        if (text == null || text.isEmpty()) {
            lines.add("");
            return lines;
        }

        // If text fits on one line, return it
        if (text.length() <= maxCharsPerLine) {
            lines.add(text);
            return lines;
        }

        // Split by common separators (colon, space, underscore, hyphen)
        String remaining = text;
        while (!remaining.isEmpty() && lines.size() < maxLines) {
            if (remaining.length() <= maxCharsPerLine) {
                lines.add(remaining);
                break;
            }

            // Find a good break point
            int breakPoint = maxCharsPerLine;

            // Look for separator characters to break on
            int colonPos = remaining.lastIndexOf(':', maxCharsPerLine);
            int spacePos = remaining.lastIndexOf(' ', maxCharsPerLine);
            int underscorePos = remaining.lastIndexOf('_', maxCharsPerLine);
            int hyphenPos = remaining.lastIndexOf('-', maxCharsPerLine);

            // Choose the best break point (prefer colon for composite classes)
            if (colonPos > maxCharsPerLine / 3) {
                breakPoint = colonPos + 1; // Include the colon, break after
            } else if (spacePos > maxCharsPerLine / 3) {
                breakPoint = spacePos + 1;
            } else if (underscorePos > maxCharsPerLine / 3) {
                breakPoint = underscorePos + 1;
            } else if (hyphenPos > maxCharsPerLine / 3) {
                breakPoint = hyphenPos + 1;
            }

            String line = remaining.substring(0, breakPoint).trim();
            lines.add(line);
            remaining = remaining.substring(breakPoint).trim();
        }

        // If there's still remaining text and we hit max lines, truncate the last line
        if (!remaining.isEmpty() && lines.size() == maxLines) {
            String lastLine = lines.get(lines.size() - 1);
            if (lastLine.length() + remaining.length() > maxCharsPerLine) {
                // Truncate with ellipsis
                lines.set(lines.size() - 1, truncateName(lastLine + " " + remaining, maxCharsPerLine));
            } else {
                lines.set(lines.size() - 1, lastLine + " " + remaining);
            }
        }

        return lines;
    }

    /**
     * Shows a warning dialog.
     */
    private static void showWarning(String message) {
        Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.WARNING);
            alert.setTitle("Warning");
            alert.setHeaderText(null);
            alert.setContentText(message);
            DialogOwner.own(alert);
            alert.showAndWait();
        });
    }
}
