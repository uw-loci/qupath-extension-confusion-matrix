package qupath.ext.confusionmatrix.ui;

import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.control.SplitPane;
import javafx.scene.input.MouseButton;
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
import qupath.ext.confusionmatrix.analysis.ImageAnalysisResult;
import qupath.ext.confusionmatrix.analysis.MarkerAnalyzer;
import qupath.ext.confusionmatrix.analysis.MultiClassAnalyzer;
import qupath.ext.confusionmatrix.analysis.ProjectAnalysisResult;
import qupath.ext.confusionmatrix.core.BootstrapAnalyzer;
import qupath.ext.confusionmatrix.core.BootstrapResult;
import qupath.ext.confusionmatrix.core.ClassDiscovery;
import qupath.ext.confusionmatrix.core.MultiClassConfusionMatrix;
import qupath.ext.confusionmatrix.core.OutlierDetector;
import qupath.ext.confusionmatrix.core.ProjectClassDiscovery;
import qupath.ext.confusionmatrix.export.CSVExporter;
import qupath.ext.confusionmatrix.export.ProjectCSVExporter;
import qupath.ext.confusionmatrix.preferences.ConfusionMatrixPreferences;
import qupath.lib.gui.QuPathGUI;
import qupath.lib.gui.prefs.PathPrefs;
import qupath.lib.gui.viewer.QuPathViewer;
import qupath.lib.images.ImageData;
import qupath.lib.objects.PathObject;
import qupath.lib.objects.hierarchy.PathObjectHierarchy;
import qupath.lib.projects.Project;
import qupath.lib.projects.ProjectImageEntry;

import java.awt.Desktop;
import java.awt.Shape;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URI;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Dialog for project-wide confusion matrix analysis.
 * <p>
 * Analyzes multiple images in a project and provides:
 * <ul>
 *   <li>Aggregated confusion matrix across selected images</li>
 *   <li>Per-image metrics with outlier detection</li>
 *   <li>View switching between aggregated and individual images</li>
 *   <li>Right-click a cell for a non-modal per-image breakdown window</li>
 * </ul>
 *
 * @author Michael Nelson
 * @author Kristin Gallik
 */
public class ProjectConfusionMatrixDialog {

    private static final Logger logger = LoggerFactory.getLogger(ProjectConfusionMatrixDialog.class);

    // Layout constants
    private static final double CELL_SIZE = 70.0;
    private static final double HEADER_SIZE = 140.0;
    private static final double TOP_HEADER_SIZE = 120.0;
    private static final double MIN_CANVAS_SIZE = 400.0;
    private static final int MAX_CHARS_PER_LINE = 12;
    private static final int MAX_LINES = 3;

    // State
    private final QuPathGUI qupath;
    private final Project<?> project;
    private ProjectClassDiscovery classDiscovery;
    private ProjectAnalysisResult projectResult;
    // One pooled result per marker in marker mode (Split classes ticked); one entry keyed "" otherwise
    private Map<String, ProjectAnalysisResult> markerResults = new LinkedHashMap<>();
    private ComboBox<String> markerCombo;
    private Label markerLabel;
    // Marker summary table, shown under the matrix in marker mode
    private final VBox markerSummaryBox = new VBox();
    private List<String> selectedClasses = new ArrayList<>();
    private Set<String> selectedOutlierMetrics = new HashSet<>();
    private OutlierDetector.Method outlierMethod = OutlierDetector.Method.ZSCORE_2;
    private int[] hoveredCell = null;
    private boolean showAggregated = true;
    private ImageAnalysisResult selectedImageResult = null;

    // Cell navigation state
    private int[] lastClickedPosition = null; // [actualIndex, predictedIndex]
    private List<PathObject> lastCellList = null;
    private int currentCellIndex = 0;

    // UI components
    private Stage stage;
    private Canvas matrixCanvas;
    private VBox imageSelectionBox;
    private VBox classSelectionBox;
    private VBox metricsBox;
    private VBox perImageSummaryBox;
    // Minimum gap for outlier flags: one control in the Outlier Detection panel and one
    // next to the flags in the Per-Image Summary, both bound to the saved preference
    private Spinner<Double> panelGapSpinner;
    private Spinner<Double> summaryGapSpinner;
    private final List<javafx.beans.property.ObjectProperty<Double>> gapBindings = new ArrayList<>();
    // Re-runs detection after the saved gap has changed; held here so the weak listener lives with the window
    private final javafx.beans.value.ChangeListener<Number> gapListener = (obs, oldValue, newValue) -> updateOutlierDetection();
    private Label statusLabel;

    /** One counter for discovery and analysis: a result overtaken by a newer run is dropped. */
    private final BackgroundJob.Generation jobs = new BackgroundJob.Generation();
    private Stage breakdownStage;
    private Label breakdownHeader;
    private TextArea breakdownText;
    private ProgressBar progressBar;
    private CheckBox splitClassesCheckBox;
    private CheckBox allDetectionsCheckBox;
    private CheckBox verboseLoggingCheckBox;
    private CheckBox bootstrapCheckBox;
    private ComboBox<String> resampleCombo;
    private static final String RESAMPLE_IMAGES = "Images";
    private static final String RESAMPLE_CELLS = "Cells";

    // Bootstrap state
    private BootstrapResult bootstrapResult;
    private ComboBox<String> viewModeCombo;
    private ComboBox<OutlierDetector.Method> outlierMethodCombo;
    private Map<ProjectImageEntry<?>, CheckBox> imageCheckboxes = new LinkedHashMap<>();
    private Map<String, CheckBox> outlierMetricCheckboxes = new LinkedHashMap<>();

    /**
     * Shows the project confusion matrix dialog.
     *
     * @param qupath the QuPath instance
     */
    public static void showDialog(QuPathGUI qupath) {
        Project<?> project = qupath.getProject();
        if (project == null) {
            showWarning("No project is currently open. Please open a project first.");
            return;
        }

        List<ProjectImageEntry<?>> entries = new ArrayList<>(project.getImageList());
        if (entries.isEmpty()) {
            showWarning("The project contains no images.");
            return;
        }

        new ProjectConfusionMatrixDialog(qupath, project).show();
    }

    private ProjectConfusionMatrixDialog(QuPathGUI qupath, Project<?> project) {
        this.qupath = qupath;
        this.project = project;

        // Default outlier metrics
        selectedOutlierMetrics.add("accuracy");
        selectedOutlierMetrics.add("f1");
    }

    // Minimum widths for resizable panels
    private static final double MIN_LEFT_WIDTH = 250.0;
    private static final double MIN_CENTER_WIDTH = 300.0;
    private static final double MIN_RIGHT_WIDTH = 250.0;

    private void show() {
        stage = new Stage();
        stage.initModality(Modality.NONE);
        stage.setTitle("Project Confusion Matrix Analysis");

        BorderPane root = new BorderPane();
        root.setPadding(new Insets(10));

        // Left panel: image selection and class selection
        VBox leftPanel = createLeftPanel();
        ScrollPane leftScroll = new ScrollPane(leftPanel);
        leftScroll.setFitToWidth(true);
        leftScroll.setMinWidth(MIN_LEFT_WIDTH);

        // Center: matrix canvas
        matrixCanvas = new Canvas(MIN_CANVAS_SIZE, MIN_CANVAS_SIZE);
        setupCanvasInteraction();
        markerSummaryBox.setPadding(new Insets(10));
        ScrollPane canvasScroll = new ScrollPane(new VBox(matrixCanvas, markerSummaryBox));
        canvasScroll.setPannable(true);
        canvasScroll.setMinWidth(MIN_CENTER_WIDTH);

        // Right panel: metrics and per-image summary
        VBox rightPanel = createRightPanel();
        ScrollPane rightScroll = new ScrollPane(rightPanel);
        rightScroll.setFitToWidth(true);
        rightScroll.setMinWidth(MIN_RIGHT_WIDTH);

        // Use SplitPane for resizable columns
        SplitPane splitPane = new SplitPane();
        splitPane.getItems().addAll(leftScroll, canvasScroll, rightScroll);

        // Set initial divider positions (proportional: 0.0 to 1.0)
        // Left ~22%, Center ~56%, Right ~22%
        splitPane.setDividerPositions(0.22, 0.78);

        // Enforce minimum widths via listener
        splitPane.widthProperty().addListener((obs, oldVal, newVal) -> {
            double totalWidth = newVal.doubleValue();
            if (totalWidth > 0) {
                double minLeftRatio = MIN_LEFT_WIDTH / totalWidth;
                double minRightRatio = 1.0 - (MIN_RIGHT_WIDTH / totalWidth);
                double minCenterEnd = 1.0 - (MIN_RIGHT_WIDTH / totalWidth);

                // Constrain first divider (left edge of center)
                if (splitPane.getDividerPositions().length > 0) {
                    double pos0 = splitPane.getDividerPositions()[0];
                    if (pos0 < minLeftRatio) {
                        splitPane.setDividerPosition(0, minLeftRatio);
                    }
                }

                // Constrain second divider (right edge of center)
                if (splitPane.getDividerPositions().length > 1) {
                    double pos1 = splitPane.getDividerPositions()[1];
                    if (pos1 > minRightRatio) {
                        splitPane.setDividerPosition(1, minRightRatio);
                    }
                    // Also ensure center has minimum width
                    double pos0 = splitPane.getDividerPositions()[0];
                    double centerWidth = (pos1 - pos0) * totalWidth;
                    if (centerWidth < MIN_CENTER_WIDTH) {
                        double neededRatio = MIN_CENTER_WIDTH / totalWidth;
                        splitPane.setDividerPosition(1, pos0 + neededRatio);
                    }
                }
            }
        });

        root.setCenter(splitPane);

        // Bottom: controls and buttons
        VBox bottomBox = createBottomBar();
        root.setBottom(bottomBox);

        // Initial analysis
        Platform.runLater(this::runInitialDiscovery);

        // Clamp dialog size to fit the user's screen (with margin for taskbar/dock)
        Rectangle2D screenBounds = Screen.getPrimary().getVisualBounds();
        double maxWidth = screenBounds.getWidth() * 0.9;
        double maxHeight = screenBounds.getHeight() * 0.9;
        double dialogWidth = Math.min(1200, maxWidth);
        double dialogHeight = Math.min(800, maxHeight);

        Scene scene = new Scene(root, dialogWidth, dialogHeight);
        stage.setScene(scene);
        stage.setMaxWidth(screenBounds.getWidth());
        stage.setMaxHeight(screenBounds.getHeight());
        // Results that arrive after the window closed are dropped
        stage.setOnHidden(e -> jobs.next());
        stage.show();

        logger.info("Project Confusion Matrix dialog opened for project with {} images",
                project.getImageList().size());
    }

    /**
     * Creates the left panel with image and class selection.
     */
    private VBox createLeftPanel() {
        VBox panel = new VBox(15);
        panel.setPadding(new Insets(10));

        // View mode selector
        Label viewLabel = new Label("View Mode");
        viewLabel.setFont(Font.font("Arial", FontWeight.BOLD, 14));

        viewModeCombo = new ComboBox<>();
        viewModeCombo.getItems().add("Aggregated (All Selected)");
        viewModeCombo.setValue("Aggregated (All Selected)");
        viewModeCombo.setMaxWidth(Double.MAX_VALUE);
        viewModeCombo.setOnAction(e -> onViewModeChanged());

        markerLabel = new Label("Marker");
        markerLabel.setFont(Font.font("Arial", FontWeight.BOLD, 14));
        markerCombo = new ComboBox<>();
        markerCombo.setMaxWidth(Double.MAX_VALUE);
        markerCombo.setTooltip(new Tooltip("Marker whose positive/negative results are shown"));
        markerCombo.setOnAction(e -> showSelectedMarker());
        setMarkerControlsVisible(false);

        // Image selection header
        Label imageHeader = new Label("Image Selection");
        imageHeader.setFont(Font.font("Arial", FontWeight.BOLD, 14));

        // Select all/none buttons
        HBox imageButtons = new HBox(10);
        Button selectAllImages = new Button("All");
        selectAllImages.setOnAction(e -> setAllImageCheckboxes(true));
        Button selectNoImages = new Button("None");
        selectNoImages.setOnAction(e -> setAllImageCheckboxes(false));
        imageButtons.getChildren().addAll(selectAllImages, selectNoImages);

        // Image checkboxes container
        imageSelectionBox = new VBox(3);
        populateImageCheckboxes();

        // Outlier detection settings
        Label outlierHeader = new Label("Outlier Detection");
        outlierHeader.setFont(Font.font("Arial", FontWeight.BOLD, 14));

        outlierMethodCombo = new ComboBox<>();
        outlierMethodCombo.getItems().addAll(OutlierDetector.Method.values());
        outlierMethodCombo.setValue(outlierMethod);
        outlierMethodCombo.setMaxWidth(Double.MAX_VALUE);
        outlierMethodCombo.setOnAction(e -> {
            outlierMethod = outlierMethodCombo.getValue();
            updateOutlierDetection();
        });

        Label gapLabel = new Label("Minimum gap below the mean:");
        panelGapSpinner = createGapSpinner();
        Label metricsLabel = new Label("Flag outliers for:");
        VBox outlierMetricsBox = new VBox(3);
        for (String metric : OutlierDetector.AVAILABLE_METRICS) {
            CheckBox cb = new CheckBox(OutlierDetector.METRIC_DISPLAY_NAMES.get(metric));
            cb.setSelected(selectedOutlierMetrics.contains(metric));
            cb.setOnAction(e -> {
                if (cb.isSelected()) {
                    selectedOutlierMetrics.add(metric);
                } else {
                    selectedOutlierMetrics.remove(metric);
                }
                updateOutlierDetection();
            });
            outlierMetricCheckboxes.put(metric, cb);
            outlierMetricsBox.getChildren().add(cb);
        }

        // Class selection header
        Label classHeader = new Label("Class Selection");
        classHeader.setFont(Font.font("Arial", FontWeight.BOLD, 14));

        HBox classButtons = new HBox(10);
        Button selectAllClasses = new Button("All");
        selectAllClasses.setOnAction(e -> setAllClassCheckboxes(true));
        Button selectNoClasses = new Button("None");
        selectNoClasses.setOnAction(e -> setAllClassCheckboxes(false));
        classButtons.getChildren().addAll(selectAllClasses, selectNoClasses);

        classSelectionBox = new VBox(3);

        panel.getChildren().addAll(
                viewLabel, viewModeCombo, markerLabel, markerCombo,
                new Separator(),
                imageHeader, imageButtons, imageSelectionBox,
                new Separator(),
                outlierHeader, outlierMethodCombo, gapLabel, panelGapSpinner, metricsLabel, outlierMetricsBox,
                new Separator(),
                classHeader, classButtons, classSelectionBox
        );

        return panel;
    }

    /**
     * Creates the right panel with metrics and per-image summary.
     */
    private VBox createRightPanel() {
        VBox panel = new VBox(15);
        panel.setPadding(new Insets(10));

        metricsBox = new VBox(5);
        perImageSummaryBox = new VBox(5);

        panel.getChildren().addAll(metricsBox, new Separator(), perImageSummaryBox);
        return panel;
    }

    /**
     * Creates the bottom bar with controls.
     */
    private VBox createBottomBar() {
        VBox box = new VBox(5);
        box.setPadding(new Insets(10, 0, 0, 0));

        // Progress bar
        progressBar = new ProgressBar();
        progressBar.setMaxWidth(Double.MAX_VALUE);
        progressBar.setVisible(false);

        // Controls row
        HBox controls = new HBox(10);
        controls.setAlignment(Pos.CENTER_LEFT);

        statusLabel = new Label("Ready");
        statusLabel.setStyle("-fx-text-fill: #666;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        splitClassesCheckBox = new CheckBox("Split classes");
        splitClassesCheckBox.setSelected(false);
        splitClassesCheckBox.setTooltip(new Tooltip(
                "Score markers separately?\n" +
                "If checked, each part of a composite class (such as FoxP3 in\n" +
                "\"Macrophage: FoxP3\") is scored as its own positive/negative call\n" +
                "on every labeled cell; a part missing from a class counts as negative.\n" +
                "If unchecked, the full class name is used."));
        splitClassesCheckBox.setOnAction(e -> runInitialDiscovery());

        allDetectionsCheckBox = new CheckBox("All Detections");
        allDetectionsCheckBox.setSelected(ConfusionMatrixPreferences.isApplyToAllDetections());
        allDetectionsCheckBox.setTooltip(new Tooltip(
                "Apply to all Detections?\n" +
                "All types of detections will be counted, not just\n" +
                "'Cell Objects' which consist of both nuclear and\n" +
                "cell boundary ROIs."));
        allDetectionsCheckBox.setOnAction(e -> {
            ConfusionMatrixPreferences.setApplyToAllDetections(allDetectionsCheckBox.isSelected());
            runInitialDiscovery();
        });

        verboseLoggingCheckBox = new CheckBox("Verbose");
        verboseLoggingCheckBox.setSelected(false);
        verboseLoggingCheckBox.setTooltip(new Tooltip("Print detailed results to the QuPath log"));

        bootstrapCheckBox = new CheckBox("Bootstrap CIs");
        bootstrapCheckBox.setSelected(false);
        bootstrapCheckBox.setTooltip(new Tooltip(
                "Bootstrap confidence intervals (default 1000 iterations, 95% interval).\n" +
                "Choose what is resampled with Resample: whole images (default) or cells."));
        bootstrapCheckBox.setOnAction(e -> {
            if (bootstrapCheckBox.isSelected()) {
                runBootstrap();
            } else {
                bootstrapResult = null;
                updateMetrics();
            }
        });

        resampleCombo = new ComboBox<>();
        resampleCombo.getItems().addAll(RESAMPLE_IMAGES, RESAMPLE_CELLS);
        resampleCombo.setValue(RESAMPLE_IMAGES);
        resampleCombo.setTooltip(new Tooltip(
                "What the bootstrap draws with replacement for the pooled project result.\n" +
                "Images: whole images are drawn and their matrices summed, so the interval\n" +
                "includes how much images differ. Needs at least 3 images; rough below 10.\n" +
                "Cells: labeled cells are drawn as if independent; the interval leaves out\n" +
                "image-to-image variation and is too narrow when images differ.\n" +
                "A single image's view always resamples cells."));
        resampleCombo.setOnAction(e -> {
            if (bootstrapCheckBox.isSelected()) {
                runBootstrap();
            }
        });
        Label resampleLabel = new Label("Resample:");

        Button refreshButton = new Button("Refresh");
        refreshButton.setOnAction(e -> runAnalysis());

        Button exportButton = new Button("Export CSV...");
        exportButton.setOnAction(e -> exportToCSV());

        Hyperlink helpLink = new Hyperlink("Documentation");
        helpLink.setOnAction(e -> {
            try {
                Desktop.getDesktop().browse(
                        new URI("https://github.com/uw-loci/qupath-extension-confusion-matrix"));
            } catch (Exception ex) {
                logger.error("Error opening documentation link", ex);
            }
        });

        Button closeButton = new Button("Close");
        closeButton.setOnAction(e -> stage.close());

        controls.getChildren().addAll(spacer, splitClassesCheckBox, allDetectionsCheckBox,
                verboseLoggingCheckBox, bootstrapCheckBox, resampleLabel, resampleCombo, refreshButton, exportButton, helpLink, closeButton);

        box.getChildren().addAll(progressBar, statusLabel, controls);
        return box;
    }

    /**
     * Populates the image selection checkboxes.
     */
    private void populateImageCheckboxes() {
        imageSelectionBox.getChildren().clear();
        imageCheckboxes.clear();

        for (ProjectImageEntry<?> entry : project.getImageList()) {
            CheckBox cb = new CheckBox(truncateName(entry.getImageName(), 30));
            cb.setMnemonicParsing(false); // names may contain underscores
            cb.setSelected(true);
            cb.setTooltip(new Tooltip(entry.getImageName()));
            cb.setOnAction(e -> updateViewModeOptions());
            imageCheckboxes.put(entry, cb);
            imageSelectionBox.getChildren().add(cb);
        }
    }

    /**
     * Updates the styling of image checkboxes based on outlier status.
     */
    private void updateImageCheckboxStyling() {
        if (projectResult == null) return;

        for (ImageAnalysisResult imgResult : projectResult.getImageResults()) {
            CheckBox cb = imageCheckboxes.get(imgResult.getEntry());
            if (cb == null) continue;

            if (imgResult.isOutlier()) {
                double severity = Math.min(imgResult.getMaxZScore() / 3.0, 1.0);
                int red = (int) (255 * severity);
                int green = (int) (200 * (1 - severity));
                cb.setStyle(String.format(Locale.ROOT, "-fx-text-fill: rgb(%d, %d, 0); -fx-font-weight: bold;", red, green));

                String outlierInfo = String.join("\n", imgResult.getOutlierReasons().values());
                cb.setTooltip(new Tooltip(imgResult.getImageName() + "\n" + outlierInfo
                        + "\nChange the minimum gap under Outlier Detection."));
            } else {
                cb.setStyle("");
                cb.setTooltip(new Tooltip(imgResult.getImageName()));
            }
        }
    }

    /**
     * Runs initial class discovery across the project.
     */
    private void runInitialDiscovery() {
        statusLabel.setText("Discovering classes...");
        progressBar.setVisible(true);
        progressBar.setProgress(-1);

        List<ProjectImageEntry<?>> entries = new ArrayList<>(project.getImageList());
        boolean splitMode = splitClassesCheckBox.isSelected();
        boolean useAllDetections = allDetectionsCheckBox != null && allDetectionsCheckBox.isSelected();

        Map<String, ImageData<BufferedImage>> openImages = openImages();
        java.util.concurrent.Callable<ProjectClassDiscovery> work =
                () -> ProjectClassDiscovery.discover(project, entries, splitMode, useAllDetections,
                        progress -> Platform.runLater(() -> progressBar.setProgress(progress)), openImages);

        BackgroundJob.startWithResult("confusion-matrix-project-discovery", logger, jobs, work, (outcome, value) -> {
            if (!outcome.isOk()) {
                progressBar.setVisible(false);
                statusLabel.setText("Class discovery failed");
                return;
            }
            classDiscovery = value;
            progressBar.setVisible(false);

            if (classDiscovery != null && classDiscovery.hasMatchingClasses()) {
                selectedClasses = new ArrayList<>(classDiscovery.getUnionClassList());
                rebuildClassSelection();
                runAnalysis();
            } else {
                statusLabel.setText("No matching classes found across project");
                drawNoDataMessage("No classes found in both cells and annotations across any image.");
            }
        });
    }

    /**
     * The project images that are open in a viewer. Call on the JavaFX thread.
     *
     * @return the viewer's image data by entry ID
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Map<String, ImageData<BufferedImage>> openImages() {
        Map<String, ImageData<BufferedImage>> open = new HashMap<>();
        for (var viewer : qupath.getAllViewers()) {
            ImageData<BufferedImage> imageData = viewer.getImageData();
            if (imageData == null) {
                continue;
            }
            ProjectImageEntry<?> entry = ((Project) project).getEntry(imageData);
            if (entry != null) {
                open.putIfAbsent(entry.getID(), imageData);
            }
        }
        return open;
    }

    /**
     * Runs the analysis on selected images.
     */
    private void runAnalysis() {
        List<ProjectImageEntry<?>> selectedEntries = getSelectedEntries();
        Map<String, ImageData<BufferedImage>> openImages = openImages();
        if (selectedEntries.isEmpty()) {
            statusLabel.setText("No images selected");
            projectResult = null;
            drawNoDataMessage("Select at least one image to analyze.");
            updateMetrics();
            return;
        }

        if (selectedClasses.isEmpty()) {
            statusLabel.setText("No classes selected");
            projectResult = null;
            drawNoDataMessage("Select at least one class to analyze.");
            updateMetrics();
            return;
        }

        statusLabel.setText("Analyzing...");
        progressBar.setVisible(true);
        progressBar.setProgress(0);

        boolean markerMode = splitClassesCheckBox.isSelected();
        List<String> markers = new ArrayList<>(selectedClasses);
        markers.remove(ClassDiscovery.NONE_CLASS);
        boolean useAllDetections = allDetectionsCheckBox != null && allDetectionsCheckBox.isSelected();
        long startTime = System.currentTimeMillis();

        // Get number of parallel threads from QuPath preferences
        int numThreads = PathPrefs.numCommandThreadsProperty().get();

        java.util.concurrent.Callable<Map<String, ProjectAnalysisResult>> work = () -> {
            {
                List<ImageAnalysisResult> results = new ArrayList<>();
                Map<String, List<ImageAnalysisResult>> perMarker = new LinkedHashMap<>();
                for (String marker : markers) {
                    perMarker.put(marker, new ArrayList<>());
                }
                int processed = 0;
                int total = selectedEntries.size();

                // Images are analyzed one at a time
                for (ProjectImageEntry<?> entry : selectedEntries) {
                    try {
                        // An image open in a viewer is scored from the viewer, unsaved changes included
                        ImageData<BufferedImage> open = openImages.get(entry.getID());
                        @SuppressWarnings("unchecked")
                        ImageData<BufferedImage> imageData = open != null ? open
                                : (ImageData<BufferedImage>) entry.readImageData();

                        if (imageData != null && markerMode) {
                            var byMarker = MarkerAnalyzer.analyze(imageData, markers, useAllDetections);
                            for (String marker : markers) {
                                perMarker.get(marker).add(new ImageAnalysisResult(entry, byMarker.get(marker)));
                            }
                        } else if (imageData != null) {
                            MultiClassAnalyzer analyzer = new MultiClassAnalyzer(selectedClasses, useAllDetections);
                            results.add(new ImageAnalysisResult(entry, analyzer.analyze(imageData)));
                        } else {
                            results.add(new ImageAnalysisResult(entry, null));
                            perMarker.values().forEach(list -> list.add(new ImageAnalysisResult(entry, null)));
                        }
                    } catch (Exception ex) {
                        logger.warn("Error analyzing {}: {}", entry.getImageName(), ex.getMessage());
                        results.add(new ImageAnalysisResult(entry, null));
                        perMarker.values().forEach(list -> list.add(new ImageAnalysisResult(entry, null)));
                    }

                    processed++;
                    int finalProcessed = processed;
                    Platform.runLater(() -> {
                        progressBar.setProgress((double) finalProcessed / total);
                        statusLabel.setText(String.format("Analyzing %d/%d...", finalProcessed, total));
                    });
                }

                long duration = System.currentTimeMillis() - startTime;
                Map<String, ProjectAnalysisResult> out = new LinkedHashMap<>();
                if (markerMode) {
                    for (String marker : markers) {
                        out.put(marker, ProjectAnalysisResult.aggregate(perMarker.get(marker),
                                List.of(MarkerAnalyzer.positive(marker), MarkerAnalyzer.negative(marker)), duration));
                    }
                } else {
                    out.put("", ProjectAnalysisResult.aggregate(results, selectedClasses, duration));
                }
                return out;
            }
        };

        BackgroundJob.startWithResult("confusion-matrix-project-analysis", logger, jobs, work, (outcome, value) -> {
            if (!outcome.isOk()) {
                progressBar.setVisible(false);
                statusLabel.setText("Analysis failed");
                return;
            }
            markerResults = value;
            String previous = markerCombo.getValue();
            markerCombo.getItems().setAll(markerMode ? markerResults.keySet() : List.of());
            String key = !markerMode ? ""
                    : markerResults.containsKey(previous) ? previous
                    : markerResults.keySet().stream().findFirst().orElse(null);
            markerCombo.setValue(markerMode ? key : null);
            setMarkerControlsVisible(markerMode);
            projectResult = key == null ? null : markerResults.get(key);
            progressBar.setVisible(false);
            if (projectResult == null) {
                statusLabel.setText("No markers to score");
                drawNoDataMessage("Select at least one marker to analyze.");
                updateMetrics();
                return;
            }

            // Clear stale bootstrap results
            bootstrapResult = null;

            // Run outlier detection
            updateOutlierDetection();

            // Update UI
            updateViewModeOptions();
            updateImageCheckboxStyling();
            updateDisplay();

            statusLabel.setText(String.format("Analysis complete: %d images, %d cells (%d ms)",
                    projectResult.getValidImageCount(),
                    projectResult.getTotalLabeledCells(),
                    projectResult.getAnalysisTimeMs()));

            // Re-run bootstrap if enabled
            if (bootstrapCheckBox != null && bootstrapCheckBox.isSelected()) {
                runBootstrap();
            }

            // Verbose output
            if (verboseLoggingCheckBox.isSelected()) {
                printConsoleSummary();
            }
        });
    }

    /**
     * @return true when Split classes is ticked and each marker is scored separately
     */
    private boolean isMarkerMode() {
        return splitClassesCheckBox != null && splitClassesCheckBox.isSelected();
    }

    private void setMarkerControlsVisible(boolean visible) {
        markerLabel.setVisible(visible);
        markerLabel.setManaged(visible);
        markerCombo.setVisible(visible);
        markerCombo.setManaged(visible);
    }

    /**
     * Shows the pooled and per-image results of the marker chosen in the Marker box.
     */
    private void showSelectedMarker() {
        String marker = markerCombo.getValue();
        if (marker == null || !markerResults.containsKey(marker)) {
            return;
        }
        projectResult = markerResults.get(marker);
        bootstrapResult = null;
        updateOutlierDetection();
        updateViewModeOptions();
        updateImageCheckboxStyling();
        updateDisplay();
        if (bootstrapCheckBox != null && bootstrapCheckBox.isSelected()) {
            runBootstrap();
        }
    }

    /**
     * @return each marker's pooled matrix, for the marker summary and the CSV export
     */
    private Map<String, MultiClassConfusionMatrix> pooledMarkerMatrices() {
        Map<String, MultiClassConfusionMatrix> pooled = new LinkedHashMap<>();
        markerResults.forEach((marker, result) -> pooled.put(marker, result.getAggregatedMatrix()));
        return pooled;
    }

    /**
     * Runs bootstrap analysis on a background thread.
     */
    private void runBootstrap() {
        MultiClassConfusionMatrix matrix = null;
        if (showAggregated && projectResult != null) {
            matrix = projectResult.getAggregatedMatrix();
        } else if (selectedImageResult != null) {
            matrix = selectedImageResult.getMatrix();
        }

        if (matrix == null || !matrix.hasLabeledData()) {
            statusLabel.setText("No data for bootstrap analysis");
            bootstrapCheckBox.setSelected(false);
            return;
        }

        statusLabel.setText("Computing bootstrap CIs...");
        bootstrapCheckBox.setDisable(true);

        int iterations = ConfusionMatrixPreferences.getBootstrapIterations();
        double confidence = ConfusionMatrixPreferences.getBootstrapConfidence();
        MultiClassConfusionMatrix matrixCopy = matrix;
        List<int[][]> imageCounts = showAggregated && projectResult != null
                ? projectResult.getPerImageCounts() : List.of();
        List<String> pooledClasses = projectResult != null ? projectResult.getAllClasses() : List.of();
        boolean wantImages = showAggregated && RESAMPLE_IMAGES.equals(resampleCombo.getValue());
        boolean byImage = wantImages && imageCounts.size() >= 3;
        String note = !wantImages ? ""
                : !byImage ? String.format(Locale.ROOT,
                        "; only %d images with data, so cells were resampled instead", imageCounts.size())
                : imageCounts.size() < 10 ? String.format(Locale.ROOT,
                        "; only %d images, so the interval is rough", imageCounts.size())
                : "";

        Task<BootstrapResult> task = new Task<>() {
            @Override
            protected BootstrapResult call() {
                BootstrapAnalyzer analyzer = new BootstrapAnalyzer(iterations, confidence);
                return byImage ? analyzer.analyzeImages(pooledClasses, imageCounts) : analyzer.analyze(matrixCopy);
            }
        };

        task.setOnSucceeded(e -> {
            bootstrapResult = task.getValue();
            bootstrapCheckBox.setDisable(false);
            updateMetrics();
            statusLabel.setText(String.format(Locale.ROOT, "Bootstrap complete: %d iterations, %.0f%% CI, resampled %d %s%s",
                    iterations, confidence * 100, bootstrapResult.getResampledUnits(),
                    bootstrapResult.getResamplingUnit(), note));

            if (verboseLoggingCheckBox.isSelected()) {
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
     * Updates outlier detection based on current settings.
     */
    private void updateOutlierDetection() {
        if (projectResult != null && !selectedOutlierMetrics.isEmpty()) {
            OutlierDetector.detectOutliers(
                    projectResult.getImageResults(),
                    selectedOutlierMetrics,
                    outlierMethod,
                    ConfusionMatrixPreferences.getOutlierMinGap());
            updateImageCheckboxStyling();
            updatePerImageSummary();
            updateMetrics();
        }
    }

    /**
     * Updates the view mode dropdown with per-image options.
     */
    private void updateViewModeOptions() {
        String currentSelection = viewModeCombo.getValue();
        viewModeCombo.getItems().clear();
        viewModeCombo.getItems().add("Aggregated (All Selected)");

        if (projectResult != null) {
            for (ImageAnalysisResult imgResult : projectResult.getImageResults()) {
                if (imgResult.hasValidData()) {
                    String name = imgResult.getImageName();
                    if (name.length() > 40) {
                        name = name.substring(0, 37) + "...";
                    }
                    viewModeCombo.getItems().add(name);
                }
            }
        }

        // Try to restore selection
        if (viewModeCombo.getItems().contains(currentSelection)) {
            viewModeCombo.setValue(currentSelection);
        } else {
            viewModeCombo.setValue("Aggregated (All Selected)");
        }
    }

    /**
     * Handles view mode changes.
     */
    private void onViewModeChanged() {
        String selected = viewModeCombo.getValue();
        if (selected == null || selected.startsWith("Aggregated")) {
            showAggregated = true;
            selectedImageResult = null;
        } else {
            showAggregated = false;
            // Find the matching image result
            if (projectResult != null) {
                for (ImageAnalysisResult imgResult : projectResult.getImageResults()) {
                    String name = imgResult.getImageName();
                    if (name.length() > 40) {
                        name = name.substring(0, 37) + "...";
                    }
                    if (name.equals(selected)) {
                        selectedImageResult = imgResult;
                        break;
                    }
                }
            }
        }
        updateDisplay();
    }

    /**
     * Updates the entire display.
     */
    private void updateDisplay() {
        drawMatrix();
        updateMetrics();
        updatePerImageSummary();
    }

    /**
     * Draws the confusion matrix.
     */
    private void drawMatrix() {
        MultiClassConfusionMatrix matrix;
        if (showAggregated && projectResult != null) {
            matrix = projectResult.getAggregatedMatrix();
        } else if (selectedImageResult != null) {
            matrix = selectedImageResult.getMatrix();
        } else {
            drawNoDataMessage("Select images and run analysis.");
            return;
        }

        if (matrix == null || !matrix.hasLabeledData()) {
            drawNoDataMessage("No labeled data available.");
            return;
        }

        int n = matrix.getClassCount();
        List<String> classNames = matrix.getClassNames();

        double matrixTop = TOP_HEADER_SIZE + 60;
        double canvasWidth = HEADER_SIZE + n * CELL_SIZE + 20;
        double canvasHeight = matrixTop + n * CELL_SIZE + 40;
        matrixCanvas.setWidth(Math.max(canvasWidth, MIN_CANVAS_SIZE));
        matrixCanvas.setHeight(Math.max(canvasHeight, MIN_CANVAS_SIZE));

        GraphicsContext gc = matrixCanvas.getGraphicsContext2D();

        gc.clearRect(0, 0, matrixCanvas.getWidth(), matrixCanvas.getHeight());
        gc.setFill(Color.WHITE);
        gc.fillRect(0, 0, matrixCanvas.getWidth(), matrixCanvas.getHeight());

        // Title
        String title = showAggregated
                ? "Aggregated Confusion Matrix (" + n + " classes)"
                : "Confusion Matrix: " + truncateName(selectedImageResult.getImageName(), 30);
        gc.setFont(Font.font("Arial", FontWeight.BOLD, 16));
        gc.setFill(Color.BLACK);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.fillText(title, HEADER_SIZE + n * CELL_SIZE / 2, 25);

        gc.setFont(Font.font("Arial", FontWeight.BOLD, 12));
        gc.fillText("Predicted", HEADER_SIZE + n * CELL_SIZE / 2, 45);

        // Vertical "Actual" label
        gc.save();
        gc.translate(20, matrixTop + n * CELL_SIZE / 2);
        gc.rotate(-90);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.fillText("Actual (Ground Truth)", 0, 0);
        gc.restore();

        // Column headers
        gc.setFont(Font.font("Arial", FontWeight.NORMAL, 10));
        gc.setFill(Color.BLACK);
        double lineHeight = 12;
        for (int j = 0; j < n; j++) {
            List<String> lines = wrapText(classNames.get(j), MAX_CHARS_PER_LINE, MAX_LINES);
            gc.save();
            gc.translate(HEADER_SIZE + j * CELL_SIZE + CELL_SIZE / 2, matrixTop - 8);
            gc.rotate(-45);
            gc.setTextAlign(TextAlignment.LEFT);
            for (int lineIdx = 0; lineIdx < lines.size(); lineIdx++) {
                gc.fillText(lines.get(lineIdx), 0, lineIdx * lineHeight);
            }
            gc.restore();
        }

        // Row headers
        gc.setTextAlign(TextAlignment.RIGHT);
        for (int i = 0; i < n; i++) {
            List<String> lines = wrapText(classNames.get(i), 18, MAX_LINES);
            double totalHeight = lines.size() * lineHeight;
            double startY = matrixTop + i * CELL_SIZE + CELL_SIZE / 2 - totalHeight / 2 + lineHeight / 2;
            for (int lineIdx = 0; lineIdx < lines.size(); lineIdx++) {
                gc.fillText(lines.get(lineIdx), HEADER_SIZE - 8, startY + lineIdx * lineHeight);
            }
        }

        // Draw cells
        int maxVal = matrix.getMaxValue();
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int value = matrix.getCount(i, j);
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
        String legendText = showAggregated
                ? "Click cell to select & navigate; click again for next. Right-click for per-image breakdown."
                : "Click cell to select & navigate; click again to jump to next.";
        gc.fillText(legendText, HEADER_SIZE, legendY);
    }

    /**
     * Draws a single matrix cell.
     */
    private void drawCell(GraphicsContext gc, double x, double y, double size,
                          int value, int maxVal, boolean isDiagonal, boolean isHovered) {
        double intensity = maxVal > 0 ? (double) value / maxVal : 0;

        Color cellColor;
        if (isHovered) {
            cellColor = Color.rgb(255, 200, 100);
        } else if (isDiagonal) {
            int green = (int) (150 + 100 * intensity);
            int blue = (int) (150 + 100 * intensity);
            cellColor = Color.rgb(100, Math.min(255, green), Math.min(255, blue));
        } else {
            if (value > 0) {
                int red = (int) (200 + 55 * intensity);
                int green = (int) (200 - 100 * intensity);
                cellColor = Color.rgb(Math.min(255, red), Math.max(100, green), 100);
            } else {
                cellColor = Color.rgb(240, 240, 240);
            }
        }

        gc.setFill(cellColor);
        gc.fillRect(x + 1, y + 1, size - 2, size - 2);

        gc.setStroke(isDiagonal ? Color.rgb(0, 100, 0) : Color.DARKGRAY);
        gc.setLineWidth(isHovered ? 3 : (isDiagonal ? 2 : 1));
        gc.strokeRect(x + 1, y + 1, size - 2, size - 2);

        gc.setFont(Font.font("Arial", FontWeight.BOLD, value > 999 ? 10 : 14));
        gc.setFill(Color.BLACK);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.fillText(String.valueOf(value), x + size / 2, y + size / 2 + 5);
        gc.setTextAlign(TextAlignment.LEFT);
    }

    /**
     * Draws a no-data message.
     */
    private void drawNoDataMessage(String message) {
        GraphicsContext gc = matrixCanvas.getGraphicsContext2D();
        gc.clearRect(0, 0, matrixCanvas.getWidth(), matrixCanvas.getHeight());
        gc.setFill(Color.WHITE);
        gc.fillRect(0, 0, matrixCanvas.getWidth(), matrixCanvas.getHeight());

        gc.setTextAlign(TextAlignment.CENTER);
        gc.setFont(Font.font("Arial", FontWeight.BOLD, 16));
        gc.setFill(Color.rgb(150, 50, 50));
        gc.fillText("No Data Available", matrixCanvas.getWidth() / 2, 100);

        gc.setFont(Font.font("Arial", FontWeight.NORMAL, 12));
        gc.setFill(Color.DARKGRAY);
        gc.fillText(message, matrixCanvas.getWidth() / 2, 130);
    }

    /**
     * Updates the metrics panel.
     */
    private void updateMetrics() {
        metricsBox.getChildren().clear();
        markerSummaryBox.getChildren().clear();

        MultiClassConfusionMatrix matrix = null;
        if (showAggregated && projectResult != null) {
            matrix = projectResult.getAggregatedMatrix();
        } else if (selectedImageResult != null) {
            matrix = selectedImageResult.getMatrix();
        }

        if (matrix == null || !matrix.hasLabeledData()) {
            Label noData = new Label("No data to display");
            noData.setStyle("-fx-text-fill: #666;");
            metricsBox.getChildren().add(noData);
            return;
        }

        if (isMarkerMode() && showAggregated && !markerResults.isEmpty()) {
            markerSummaryBox.getChildren().setAll(MarkerSummary.create(pooledMarkerMatrices()));
        } else {
            markerSummaryBox.getChildren().clear();
        }

        String headerText = showAggregated ? "Aggregated Metrics" : "Image Metrics";
        if (isMarkerMode()) {
            headerText += ": " + markerCombo.getValue();
        }
        Label header = new Label(headerText);
        header.setFont(Font.font("Arial", FontWeight.BOLD, 14));
        metricsBox.getChildren().add(header);
        if (bootstrapResult != null) {
            Label unit = new Label(String.format(Locale.ROOT, "Intervals: %.0f%%, resampled %d %s",
                    bootstrapResult.getConfidenceLevel() * 100, bootstrapResult.getResampledUnits(),
                    bootstrapResult.getResamplingUnit()));
            unit.setStyle("-fx-text-fill: #666; -fx-font-size: 10px;");
            metricsBox.getChildren().add(unit);
        }

        // Primary recommended metrics (Metrics Reloaded)
        addMetricRowWithTooltip("Balanced Accuracy",
                formatMetricWithCI(BootstrapAnalyzer.BALANCED_ACCURACY, matrix.getBalancedAccuracy()),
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
                formatMetricWithCI(BootstrapAnalyzer.MCC, matrix.getMatthewsCorrelationCoefficient()),
                "Matthews Correlation Coefficient (multi-class form).\n" +
                "Uses every cell of the confusion matrix.\n\n" +
                "Interpretation:\n" +
                "+1 = perfect, 0 = no better than chance,\n" +
                "below 0 = worse than chance\n" +
                "(the minimum is -1 only for two classes).");
        addMetricRowWithTooltip("Cohen's Kappa",
                formatMetricWithCI(BootstrapAnalyzer.COHENS_KAPPA, matrix.getCohensKappa()),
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
        Label macroHeader = new Label("Macro Averages");
        macroHeader.setFont(Font.font("Arial", FontWeight.BOLD, 12));
        metricsBox.getChildren().add(macroHeader);

        addMetricRowWithTooltip("Macro Precision",
                formatMetricWithCI(BootstrapAnalyzer.MACRO_PRECISION, matrix.getMacroPrecision()),
                "Macro Precision = unweighted average of per-class Precision,\n" +
                "over classes that have ground truth (prediction-only\n" +
                "classes such as None are left out).\n\n" +
                "Precision answers: 'When the classifier predicts class X,\n" +
                "how often is it correct?'\n\n" +
                "Precision = TP / (TP + FP)\n\n" +
                "Low precision means many false positives (false alarms).\n" +
                "Important when false alarms are costly (e.g., unnecessary treatments).");
        addMetricRowWithTooltip("Macro Recall",
                formatMetricWithCI(BootstrapAnalyzer.MACRO_RECALL, matrix.getMacroRecall()),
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
                formatMetricWithCI(BootstrapAnalyzer.MACRO_F1, matrix.getMacroF1()));

        metricsBox.getChildren().add(new Separator());

        // Overall Accuracy (with warning if imbalanced)
        Label accLabel = new Label("Overall Accuracy");
        Label accValue = new Label(formatMetricWithCI(BootstrapAnalyzer.ACCURACY, matrix.getOverallAccuracy()));
        accValue.setStyle("-fx-font-weight: bold;");
        HBox accRow = new HBox(10, accLabel, accValue);
        accLabel.setMinWidth(100);

        if (matrix.hasClassImbalance()) {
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

        // Per-class metrics
        Label perClassHeader = new Label("Per-Class Metrics");
        perClassHeader.setFont(Font.font("Arial", FontWeight.BOLD, 14));
        metricsBox.getChildren().add(perClassHeader);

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
                "This assumes FP and FN have equal cost - often NOT true in pathology.\n\n" +
                "Example: Missing a tumor cell (FN) = missed diagnosis.\n" +
                "A false alarm (FP) = just extra review.\n" +
                "-> For critical cells, prioritize Recall over F1."));
        f1HeaderBox.getChildren().addAll(f1Header, f1Warn);

        grid.add(classHeader, 0, 0);
        grid.add(nHeader, 1, 0);
        grid.add(pHeader, 2, 0);
        grid.add(rHeader, 3, 0);
        grid.add(f1HeaderBox, 4, 0);

        List<String> classNames = matrix.getClassNames();
        int minSamplesThreshold = 30;

        for (int i = 0; i < classNames.size(); i++) {
            String fullName = classNames.get(i);
            String displayName = truncateName(fullName, 10);
            Label nameLabel = new Label(displayName);
            if (!displayName.equals(fullName)) {
                nameLabel.setTooltip(new Tooltip(fullName));
            }

            int sampleCount = matrix.getActualTotal(i);
            Label nLabel = new Label(String.valueOf(sampleCount));

            // Highlight small sample classes
            if (sampleCount < minSamplesThreshold && sampleCount > 0) {
                nLabel.setStyle("-fx-text-fill: #cc6600;");
                nLabel.setTooltip(new Tooltip("Small sample size (<30). Metrics may be unreliable."));
            }

            grid.add(nameLabel, 0, i + 1);
            grid.add(nLabel, 1, i + 1);
            grid.add(new Label(String.format("%.2f", matrix.getPrecision(i))), 2, i + 1);
            grid.add(new Label(String.format("%.2f", matrix.getRecall(i))), 3, i + 1);
            grid.add(new Label(String.format("%.2f", matrix.getF1Score(i))), 4, i + 1);
        }

        metricsBox.getChildren().add(grid);

        // Data summary
        metricsBox.getChildren().add(new Separator());
        Label summaryHeader = new Label("Data Summary");
        summaryHeader.setFont(Font.font("Arial", FontWeight.BOLD, 14));
        metricsBox.getChildren().add(summaryHeader);

        if (showAggregated && projectResult != null) {
            addMetricRow("Images", String.valueOf(projectResult.getValidImageCount()));
            addMetricRow("Outliers", String.valueOf(projectResult.getOutlierCount()));
        }
        addMetricRow("Total Cells", String.valueOf(matrix.getTotalCells()));
        addMetricRow("Labeled", String.valueOf(matrix.getTotalLabeled()));
        addMetricRow("Coverage", String.format("%.1f%%", matrix.getCoverage()));

        if (matrix.hasClassImbalance()) {
            addMetricRow("Imbalance Ratio", String.format("%.1f:1", matrix.getClassImbalanceRatio()));
        }
    }

    /**
     * Adds a metric row with a tooltip explanation.
     */
    private void addMetricRowWithTooltip(String name, String value, String tooltipText) {
        HBox row = new HBox(10);
        Label nameLabel = new Label(name + ":");
        nameLabel.setMinWidth(100);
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
        nameLabel.setMinWidth(100);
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

    /**
     * Updates the per-image summary table.
     */
    private void updatePerImageSummary() {
        perImageSummaryBox.getChildren().clear();

        if (projectResult == null || !showAggregated) {
            return;
        }

        Label header = new Label("Per-Image Summary");
        header.setFont(Font.font("Arial", FontWeight.BOLD, 14));
        perImageSummaryBox.getChildren().add(header);

        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(3);

        grid.add(createBoldLabel("Image"), 0, 0);
        grid.add(createBoldLabel("Acc"), 1, 0);
        grid.add(createBoldLabel("F1"), 2, 0);
        grid.add(createBoldLabel("N"), 3, 0);

        int row = 1;
        for (ImageAnalysisResult imgResult : projectResult.getImageResults()) {
            String name = truncateName(imgResult.getImageName(), 15);
            Label nameLabel = new Label(name);
            nameLabel.setTooltip(new Tooltip(imgResult.getImageName()));

            if (imgResult.isOutlier()) {
                nameLabel.setStyle("-fx-text-fill: #c00; -fx-font-weight: bold;");
            }

            grid.add(nameLabel, 0, row);

            if (imgResult.hasValidData()) {
                Label accLabel = new Label(String.format("%.2f", imgResult.getMetric("accuracy")));
                Label f1Label = new Label(String.format("%.2f", imgResult.getMetric("f1")));
                Label nLabel = new Label(String.valueOf(imgResult.getLabeledCount()));

                if (imgResult.isOutlierFor("accuracy")) {
                    accLabel.setStyle("-fx-text-fill: #c00;");
                }
                if (imgResult.isOutlierFor("f1")) {
                    f1Label.setStyle("-fx-text-fill: #c00;");
                }

                grid.add(accLabel, 1, row);
                grid.add(f1Label, 2, row);
                grid.add(nLabel, 3, row);
            } else {
                grid.add(new Label("N/A"), 1, row);
                grid.add(new Label("N/A"), 2, row);
                grid.add(new Label("0"), 3, row);
            }

            row++;
        }

        perImageSummaryBox.getChildren().add(grid);

        List<ImageAnalysisResult> flagged = projectResult.getImageResults().stream()
                .filter(ImageAnalysisResult::isOutlier)
                .toList();
        if (!flagged.isEmpty()) {
            Label outlierHeader = createBoldLabel("Flagged images");
            VBox reasons = new VBox(4);
            for (ImageAnalysisResult imgResult : flagged) {
                for (String reason : imgResult.getOutlierReasons().values()) {
                    Label l = new Label(imgResult.getImageName() + ": " + reason);
                    l.setWrapText(true);
                    l.setStyle("-fx-text-fill: #c00;");
                    reasons.getChildren().add(l);
                }
            }
            if (summaryGapSpinner == null) {
                summaryGapSpinner = createGapSpinner();
            }
            Label where = new Label("Change the minimum gap here or under Outlier Detection on the left:");
            where.setWrapText(true);
            HBox gapRow = new HBox(8, new Label("Minimum gap below the mean:"), summaryGapSpinner);
            gapRow.setAlignment(Pos.CENTER_LEFT);
            perImageSummaryBox.getChildren().addAll(new Separator(), outlierHeader, reasons, where, gapRow);
        }
    }

    /**
     * Creates a spinner for the outlier minimum gap, bound to the saved preference.
     * Changing it re-runs outlier detection.
     *
     * @return the spinner
     */
    private Spinner<Double> createGapSpinner() {
        Spinner<Double> spinner = new Spinner<>(0.0, 1.0, ConfusionMatrixPreferences.getOutlierMinGap(), 0.01);
        spinner.setEditable(true);
        spinner.setPrefWidth(90);
        spinner.setTooltip(new Tooltip(
                "An image is flagged only when it is at least this far below the mean of the\n" +
                "images (in the metric's own units, e.g. 0.05 = 5 percentage points of accuracy),\n" +
                "in addition to the statistical rule chosen above."));
        var bound = ConfusionMatrixPreferences.outlierMinGapProperty().asObject();
        gapBindings.add(bound);
        spinner.getValueFactory().valueProperty().bindBidirectional(bound);
        if (gapBindings.size() == 1) {
            ConfusionMatrixPreferences.outlierMinGapProperty().addListener(new javafx.beans.value.WeakChangeListener<>(gapListener));
        }
        return spinner;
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
     * Sets up mouse interaction on the canvas.
     */
    private void setupCanvasInteraction() {
        matrixCanvas.setOnMouseMoved((MouseEvent event) -> {
            int[] newHovered = getCellAtPosition(event.getX(), event.getY());
            if (!Arrays.equals(newHovered, hoveredCell)) {
                hoveredCell = newHovered;
                drawMatrix();
                matrixCanvas.setCursor(hoveredCell != null ? Cursor.HAND : Cursor.DEFAULT);
            }
        });

        matrixCanvas.setOnMouseClicked((MouseEvent event) -> {
            int[] clicked = getCellAtPosition(event.getX(), event.getY());
            if (clicked == null) {
                return;
            }
            if (event.getButton() == MouseButton.SECONDARY) {
                showCellBreakdownWindow(clicked[0], clicked[1]);
            } else if (event.getButton() == MouseButton.PRIMARY) {
                handleCellClick(clicked[0], clicked[1]);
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
     * Gets the cell at mouse position.
     */
    private int[] getCellAtPosition(double mouseX, double mouseY) {
        MultiClassConfusionMatrix matrix = showAggregated && projectResult != null
                ? projectResult.getAggregatedMatrix()
                : (selectedImageResult != null ? selectedImageResult.getMatrix() : null);

        if (matrix == null) return null;

        int n = matrix.getClassCount();
        double matrixTop = TOP_HEADER_SIZE + 60;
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
     * Handles a left-click on a cell: selects matching cells in the open image and
     * navigates to one. Repeated clicks on the same cell cycle through the matches.
     */
    private void handleCellClick(int actualIndex, int predictedIndex) {
        if (showAggregated && projectResult != null) {
            selectCellsInCurrentImage(actualIndex, predictedIndex);
        } else if (selectedImageResult != null) {
            // Try to select cells in the current viewer
            selectCellsForImage(selectedImageResult, actualIndex, predictedIndex);
        }
    }

    /**
     * Shows the per-image breakdown for a cell in a non-modal, always-on-top window.
     * One window is reused; a later right-click replaces its contents.
     *
     * @param actualIndex row (actual class) index
     * @param predictedIndex column (predicted class) index
     */
    private void showCellBreakdownWindow(int actualIndex, int predictedIndex) {
        if (projectResult == null) return;

        String actualClass = projectResult.getAllClasses().get(actualIndex);
        String predictedClass = projectResult.getAllClasses().get(predictedIndex);
        int totalCount = projectResult.getAggregatedMatrix().getCount(actualIndex, predictedIndex);

        if (breakdownStage == null) {
            breakdownHeader = new Label();
            breakdownHeader.setStyle("-fx-font-weight: bold;");

            breakdownText = new TextArea();
            breakdownText.setEditable(false);
            breakdownText.setWrapText(true);
            breakdownText.setPrefRowCount(10);
            breakdownText.setPrefColumnCount(40);
            VBox.setVgrow(breakdownText, Priority.ALWAYS);

            Label hint = new Label("Right-click another cell to update. Counts are across all selected images.");
            hint.setStyle("-fx-font-size: 10px; -fx-text-fill: gray;");
            hint.setWrapText(true);

            VBox content = new VBox(8, breakdownHeader, breakdownText, hint);
            content.setPadding(new Insets(10));

            breakdownStage = new Stage();
            breakdownStage.initModality(Modality.NONE);
            breakdownStage.initOwner(stage);
            breakdownStage.setAlwaysOnTop(true);
            breakdownStage.setTitle("Cell Breakdown");
            breakdownStage.setScene(new Scene(content));
        }

        breakdownHeader.setText(String.format("Actual: %s -> Predicted: %s   (Total: %d cells)",
                actualClass, predictedClass, totalCount));
        breakdownText.setText(projectResult.getCellBreakdownText(actualIndex, predictedIndex));

        if (!breakdownStage.isShowing()) {
            breakdownStage.show();
        }
        breakdownStage.toFront();
    }

    /**
     * Tries to select cells in the currently open image.
     */
    private void selectCellsInCurrentImage(int actualIndex, int predictedIndex) {
        ImageData<BufferedImage> currentImageData = qupath.getImageData();
        if (currentImageData == null) {
            return;
        }

        // Find matching image result
        String currentImageName = null;
        var currentProject = qupath.getProject();
        if (currentProject != null) {
            var entry = currentProject.getEntry(currentImageData);
            if (entry != null) {
                currentImageName = entry.getImageName();
            }
        }

        if (currentImageName == null) return;

        // Find the corresponding ImageAnalysisResult
        for (ImageAnalysisResult imgResult : projectResult.getImageResults()) {
            if (imgResult.getImageName().equals(currentImageName)) {
                selectCellsForImage(imgResult, actualIndex, predictedIndex);
                return;
            }
        }
    }

    /**
     * Selects cells for a specific image and matrix position, and navigates to one.
     * Clicking the same position again will navigate to the next cell not in the current view.
     */
    private void selectCellsForImage(ImageAnalysisResult imgResult, int actualIndex, int predictedIndex) {
        ImageData<BufferedImage> currentImageData = qupath.getImageData();
        if (currentImageData == null) {
            statusLabel.setText("No image open in viewer");
            return;
        }

        // Check if the open image matches
        String currentImageName = null;
        var currentProject = qupath.getProject();
        if (currentProject != null) {
            var entry = currentProject.getEntry(currentImageData);
            if (entry != null) {
                currentImageName = entry.getImageName();
            }
        }

        if (!imgResult.getImageName().equals(currentImageName)) {
            statusLabel.setText("Open the image to select cells: " + truncateName(imgResult.getImageName(), 30));
            return;
        }

        // Get cells for this position
        MultiClassConfusionMatrix matrix = imgResult.getMatrix();
        if (matrix == null) return;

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
                    currentImageData, matrix, actualIndex, predictedIndex, useAllDetections);
            lastClickedPosition = new int[]{actualIndex, predictedIndex};
            lastCellList = cells;
            currentCellIndex = 0;
        }

        if (cells.isEmpty()) {
            statusLabel.setText("No cells in this category");
            return;
        }

        PathObjectHierarchy hierarchy = currentImageData.getHierarchy();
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

        statusLabel.setText(String.format("Selected %d cells - click again to navigate", cells.size()));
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
     * Rebuilds class selection checkboxes.
     */
    private void rebuildClassSelection() {
        classSelectionBox.getChildren().clear();

        if (classDiscovery != null && classDiscovery.hasMatchingClasses()) {
            // Add None/Ignore* consolidation note if applicable
            if (classDiscovery.hasNoneClassConsolidation() &&
                    classDiscovery.getUnionClasses().contains(ClassDiscovery.NONE_CLASS)) {
                VBox noteBox = new VBox(3);
                noteBox.setStyle("-fx-background-color: #e8f0ff; -fx-padding: 5; -fx-border-color: #0066cc; -fx-border-radius: 3;");

                Label noteLabel = new Label("Note: 'None' class consolidation");
                noteLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: #0066cc; -fx-font-size: 10px;");
                noteBox.getChildren().add(noteLabel);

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
                detail.setStyle("-fx-text-fill: #0066cc; -fx-font-size: 9px;");
                noteBox.getChildren().add(detail);

                classSelectionBox.getChildren().add(noteBox);
            }

            for (String className : classDiscovery.getUnionClassList()) {
                CheckBox cb = new CheckBox(truncateName(className, 25));
                cb.setMnemonicParsing(false); // names may contain underscores
                cb.setSelected(selectedClasses.contains(className));
                cb.setTooltip(new Tooltip(className));
                cb.setOnAction(e -> {
                    if (cb.isSelected()) {
                        if (!selectedClasses.contains(className)) {
                            selectedClasses.add(className);
                        }
                    } else {
                        selectedClasses.remove(className);
                    }
                });
                classSelectionBox.getChildren().add(cb);
            }
        }
    }

    private void setAllImageCheckboxes(boolean selected) {
        for (CheckBox cb : imageCheckboxes.values()) {
            cb.setSelected(selected);
        }
        updateViewModeOptions();
    }

    private void setAllClassCheckboxes(boolean selected) {
        for (var node : classSelectionBox.getChildren()) {
            if (node instanceof CheckBox cb) {
                cb.setSelected(selected);
            }
        }
        selectedClasses.clear();
        if (selected && classDiscovery != null) {
            selectedClasses.addAll(classDiscovery.getUnionClassList());
        }
    }

    private List<ProjectImageEntry<?>> getSelectedEntries() {
        return imageCheckboxes.entrySet().stream()
                .filter(e -> e.getValue().isSelected())
                .map(Map.Entry::getKey)
                .collect(Collectors.toList());
    }

    /**
     * Exports to CSV.
     */
    private void exportToCSV() {
        if (projectResult == null) {
            showWarning("No data to export. Run analysis first.");
            return;
        }

        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Project Confusion Matrix");
        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        try {
            File initialDir = project.getPath().getParent().toFile();
            if (initialDir.isDirectory()) {
                fileChooser.setInitialDirectory(initialDir);
            }
        } catch (Exception e) {
            // Ignore
        }

        String projectName = project.getPath().getFileName().toString();
        fileChooser.setInitialFileName(ProjectCSVExporter.generateFilename(projectName));

        File file = fileChooser.showSaveDialog(stage);
        if (file != null) {
            boolean exported = isMarkerMode()
                    ? CSVExporter.exportMarkersToCSV(pooledMarkerMatrices(), file, projectName)
                    : ProjectCSVExporter.exportToCSV(projectResult, file, projectName, true, bootstrapResult);
            if (exported) {
                statusLabel.setText("Exported to " + file.getName());
            } else {
                showWarning("Failed to export CSV. Check log for details.");
            }
        }
    }

    /**
     * Prints console summary.
     */
    private void printConsoleSummary() {
        if (projectResult == null) return;

        StringBuilder sb = new StringBuilder();
        sb.append("\n========== PROJECT CONFUSION MATRIX ANALYSIS ==========\n");
        sb.append(String.format("Images analyzed: %d\n", projectResult.getImageResults().size()));
        sb.append(String.format("Images with valid data: %d\n", projectResult.getValidImageCount()));
        sb.append(String.format("Outliers detected: %d\n", projectResult.getOutlierCount()));
        sb.append(String.format("Analysis time: %d ms\n", projectResult.getAnalysisTimeMs()));
        sb.append("\n");

        MultiClassConfusionMatrix agg = projectResult.getAggregatedMatrix();
        sb.append("--- AGGREGATED METRICS ---\n");
        sb.append(String.format("Accuracy:          %.4f\n", agg.getOverallAccuracy()));
        sb.append(String.format("Macro Precision:   %.4f\n", agg.getMacroPrecision()));
        sb.append(String.format("Macro Recall:      %.4f\n", agg.getMacroRecall()));
        sb.append(String.format("Macro Specificity: %.4f\n", agg.getMacroSpecificity()));
        sb.append(String.format("Macro F1:          %.4f\n", agg.getMacroF1()));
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

        sb.append("--- PER-IMAGE SUMMARY ---\n");
        sb.append(String.format("%-30s %8s %8s %8s %8s\n", "Image", "Acc", "F1", "Cells", "Outlier"));
        for (ImageAnalysisResult imgResult : projectResult.getImageResults()) {
            String name = imgResult.getImageName();
            if (name.length() > 30) name = name.substring(0, 27) + "...";
            sb.append(String.format("%-30s %8.4f %8.4f %8d %8s\n",
                    name,
                    imgResult.getMetric("accuracy"),
                    imgResult.getMetric("f1"),
                    imgResult.getLabeledCount(),
                    imgResult.isOutlier() ? "*" : ""));
        }

        sb.append("========================================================\n");
        logger.info(sb.toString());
    }

    private String truncateName(String name, int maxLength) {
        if (name == null) return "";
        if (name.length() <= maxLength) return name;
        return name.substring(0, maxLength - 2) + "..";
    }

    private List<String> wrapText(String text, int maxCharsPerLine, int maxLines) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            lines.add("");
            return lines;
        }
        if (text.length() <= maxCharsPerLine) {
            lines.add(text);
            return lines;
        }

        String remaining = text;
        while (!remaining.isEmpty() && lines.size() < maxLines) {
            if (remaining.length() <= maxCharsPerLine) {
                lines.add(remaining);
                break;
            }

            int breakPoint = maxCharsPerLine;
            int colonPos = remaining.lastIndexOf(':', maxCharsPerLine);
            int spacePos = remaining.lastIndexOf(' ', maxCharsPerLine);
            int underscorePos = remaining.lastIndexOf('_', maxCharsPerLine);

            if (colonPos > maxCharsPerLine / 3) {
                breakPoint = colonPos + 1;
            } else if (spacePos > maxCharsPerLine / 3) {
                breakPoint = spacePos + 1;
            } else if (underscorePos > maxCharsPerLine / 3) {
                breakPoint = underscorePos + 1;
            }

            lines.add(remaining.substring(0, breakPoint).trim());
            remaining = remaining.substring(breakPoint).trim();
        }

        if (!remaining.isEmpty() && lines.size() == maxLines) {
            String lastLine = lines.get(lines.size() - 1);
            lines.set(lines.size() - 1, truncateName(lastLine + " " + remaining, maxCharsPerLine));
        }

        return lines;
    }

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
