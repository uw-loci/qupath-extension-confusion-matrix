package qupath.ext.confusionmatrix;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.ext.confusionmatrix.preferences.CMPreferences;
import qupath.ext.confusionmatrix.ui.ConfusionMatrixDialog;
import qupath.ext.confusionmatrix.ui.ProjectConfusionMatrixDialog;
import qupath.lib.common.Version;
import qupath.lib.gui.QuPathGUI;
import qupath.lib.gui.extensions.GitHubProject;
import qupath.lib.gui.extensions.QuPathExtension;

import java.util.ResourceBundle;

/**
 * QuPath extension for interactive confusion matrix analysis.
 * <p>
 * This extension enables users to evaluate classifier performance by comparing
 * automated cell classifications against manually labeled ground truth points.
 * <p>
 * Key features:
 * <ul>
 *   <li>Visual confusion matrix display with color-coded cells</li>
 *   <li>Interactive cell selection in QuPath by clicking matrix quadrants</li>
 *   <li>Performance metrics: accuracy, precision, recall, F1, specificity</li>
 *   <li>Persistent preferences for class names</li>
 * </ul>
 *
 * @author Michael Nelson
 * @author Kristin Gallik
 */
public class ConfusionMatrixExtension implements QuPathExtension, GitHubProject {

    private static final Logger logger = LoggerFactory.getLogger(ConfusionMatrixExtension.class);

    // Load extension metadata from resource bundle
    private static final ResourceBundle resources =
            ResourceBundle.getBundle("qupath.ext.confusionmatrix.ui.strings");

    private static final String EXTENSION_NAME = resources.getString("name");
    private static final String EXTENSION_DESCRIPTION = resources.getString("description");
    private static final Version EXTENSION_QUPATH_VERSION = Version.parse("v0.6.0");
    private static final GitHubRepo EXTENSION_REPOSITORY =
            GitHubRepo.create(EXTENSION_NAME, "MichaelSNelson", "qupath-extension-confusion-matrix");

    @Override
    public String getName() {
        return EXTENSION_NAME;
    }

    @Override
    public String getDescription() {
        return EXTENSION_DESCRIPTION;
    }

    @Override
    public Version getQuPathVersion() {
        return EXTENSION_QUPATH_VERSION;
    }

    @Override
    public GitHubRepo getRepository() {
        return EXTENSION_REPOSITORY;
    }

    @Override
    public void installExtension(QuPathGUI qupath) {
        logger.info("Installing extension: {}", EXTENSION_NAME);

        // Register persistent preferences
        CMPreferences.installPreferences();

        // Build menu on FX thread
        Platform.runLater(() -> addMenuItems(qupath));
    }

    /**
     * Adds menu items for the extension.
     */
    private void addMenuItems(QuPathGUI qupath) {
        // Create or get the top level Extensions > Confusion Matrix menu
        var extensionMenu = qupath.getMenu("Extensions>" + EXTENSION_NAME, true);

        // 1) Analyze Current Image (requires an image to be open)
        MenuItem analyzeItem = new MenuItem(resources.getString("menu.analyze"));
        // Only require an image to be open - the dialog handles validation
        analyzeItem.disableProperty().bind(qupath.imageDataProperty().isNull());
        analyzeItem.setOnAction(e -> {
            logger.info("Opening Confusion Matrix analysis dialog for current image");
            ConfusionMatrixDialog.showDialog(qupath);
        });

        // 2) Analyze Project (requires a project with images)
        MenuItem projectItem = new MenuItem("Analyze Project...");
        projectItem.disableProperty().bind(
                Bindings.createBooleanBinding(
                        () -> qupath.getProject() == null ||
                              qupath.getProject().getImageList().isEmpty(),
                        qupath.projectProperty()
                )
        );
        projectItem.setOnAction(e -> {
            logger.info("Opening Project Confusion Matrix analysis dialog");
            ProjectConfusionMatrixDialog.showDialog(qupath);
        });

        // Add menu items
        extensionMenu.getItems().addAll(analyzeItem, new SeparatorMenuItem(), projectItem);

        logger.info("Menu items added for extension: {}", EXTENSION_NAME);
    }
}
