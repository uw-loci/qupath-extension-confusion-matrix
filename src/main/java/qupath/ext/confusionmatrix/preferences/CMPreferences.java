package qupath.ext.confusionmatrix.preferences;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.StringProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.lib.gui.prefs.PathPrefs;

/**
 * Manages persistent preferences for the Confusion Matrix extension.
 * Uses QuPath's PathPrefs system for cross-session persistence.
 *
 * @author Michael Nelson
 * @author Kristin Gallik
 */
public class CMPreferences {

    private static final Logger logger = LoggerFactory.getLogger(CMPreferences.class);

    // Preference key prefix for namespace isolation
    private static final String PREFIX = "confusionmatrix.";

    // Default values
    private static final String DEFAULT_POSITIVE_CLASS = "YAP";
    private static final String DEFAULT_NEGATIVE_PREFIX = "Ignore";
    private static final boolean DEFAULT_SHOW_NORMALIZED = false;
    private static final boolean DEFAULT_APPLY_TO_ALL_DETECTIONS = false;
    private static final double DEFAULT_DIALOG_WIDTH = 1050.0;
    private static final double DEFAULT_DIALOG_HEIGHT = 700.0;
    private static final int DEFAULT_BOOTSTRAP_ITERATIONS = 1000;
    private static final double DEFAULT_BOOTSTRAP_CONFIDENCE = 0.95;

    // Properties - initialized on first call to installPreferences()
    private static StringProperty positiveClassProperty;
    private static StringProperty negativePrefixProperty;
    private static BooleanProperty showNormalizedProperty;
    private static BooleanProperty applyToAllDetectionsProperty;
    private static DoubleProperty dialogWidthProperty;
    private static DoubleProperty dialogHeightProperty;
    private static IntegerProperty bootstrapIterationsProperty;
    private static DoubleProperty bootstrapConfidenceProperty;

    private CMPreferences() {
        // Utility class - prevent instantiation
    }

    /**
     * Installs preferences and creates the persistent properties.
     * Should be called once during extension initialization.
     */
    public static void installPreferences() {
        logger.info("Installing Confusion Matrix preferences");

        positiveClassProperty = PathPrefs.createPersistentPreference(
                PREFIX + "positiveClass", DEFAULT_POSITIVE_CLASS);

        negativePrefixProperty = PathPrefs.createPersistentPreference(
                PREFIX + "negativePrefix", DEFAULT_NEGATIVE_PREFIX);

        showNormalizedProperty = PathPrefs.createPersistentPreference(
                PREFIX + "showNormalized", DEFAULT_SHOW_NORMALIZED);

        applyToAllDetectionsProperty = PathPrefs.createPersistentPreference(
                PREFIX + "applyToAllDetections", DEFAULT_APPLY_TO_ALL_DETECTIONS);

        dialogWidthProperty = PathPrefs.createPersistentPreference(
                PREFIX + "dialogWidth", DEFAULT_DIALOG_WIDTH);

        dialogHeightProperty = PathPrefs.createPersistentPreference(
                PREFIX + "dialogHeight", DEFAULT_DIALOG_HEIGHT);

        bootstrapIterationsProperty = PathPrefs.createPersistentPreference(
                PREFIX + "bootstrapIterations", DEFAULT_BOOTSTRAP_ITERATIONS);

        bootstrapConfidenceProperty = PathPrefs.createPersistentPreference(
                PREFIX + "bootstrapConfidence", DEFAULT_BOOTSTRAP_CONFIDENCE);

        logger.info("Confusion Matrix preferences installed");
    }

    // === Property accessors (for UI binding) ===

    public static StringProperty positiveClassProperty() {
        return positiveClassProperty;
    }

    public static StringProperty negativePrefixProperty() {
        return negativePrefixProperty;
    }

    public static BooleanProperty showNormalizedProperty() {
        return showNormalizedProperty;
    }

    public static BooleanProperty applyToAllDetectionsProperty() {
        return applyToAllDetectionsProperty;
    }

    public static DoubleProperty dialogWidthProperty() {
        return dialogWidthProperty;
    }

    public static DoubleProperty dialogHeightProperty() {
        return dialogHeightProperty;
    }

    // === Convenience value getters ===

    public static String getPositiveClass() {
        return positiveClassProperty != null ? positiveClassProperty.get() : DEFAULT_POSITIVE_CLASS;
    }

    public static void setPositiveClass(String className) {
        if (positiveClassProperty != null) {
            positiveClassProperty.set(className);
        }
    }

    public static String getNegativePrefix() {
        return negativePrefixProperty != null ? negativePrefixProperty.get() : DEFAULT_NEGATIVE_PREFIX;
    }

    public static void setNegativePrefix(String prefix) {
        if (negativePrefixProperty != null) {
            negativePrefixProperty.set(prefix);
        }
    }

    public static boolean isShowNormalized() {
        return showNormalizedProperty != null ? showNormalizedProperty.get() : DEFAULT_SHOW_NORMALIZED;
    }

    public static void setShowNormalized(boolean normalized) {
        if (showNormalizedProperty != null) {
            showNormalizedProperty.set(normalized);
        }
    }

    public static boolean isApplyToAllDetections() {
        return applyToAllDetectionsProperty != null ? applyToAllDetectionsProperty.get() : DEFAULT_APPLY_TO_ALL_DETECTIONS;
    }

    public static void setApplyToAllDetections(boolean applyToAll) {
        if (applyToAllDetectionsProperty != null) {
            applyToAllDetectionsProperty.set(applyToAll);
        }
    }

    public static double getDialogWidth() {
        return dialogWidthProperty != null ? dialogWidthProperty.get() : DEFAULT_DIALOG_WIDTH;
    }

    public static void setDialogWidth(double width) {
        if (dialogWidthProperty != null) {
            dialogWidthProperty.set(width);
        }
    }

    public static double getDialogHeight() {
        return dialogHeightProperty != null ? dialogHeightProperty.get() : DEFAULT_DIALOG_HEIGHT;
    }

    public static void setDialogHeight(double height) {
        if (dialogHeightProperty != null) {
            dialogHeightProperty.set(height);
        }
    }

    // === Bootstrap preferences ===

    public static IntegerProperty bootstrapIterationsProperty() {
        return bootstrapIterationsProperty;
    }

    public static DoubleProperty bootstrapConfidenceProperty() {
        return bootstrapConfidenceProperty;
    }

    public static int getBootstrapIterations() {
        return bootstrapIterationsProperty != null ? bootstrapIterationsProperty.get() : DEFAULT_BOOTSTRAP_ITERATIONS;
    }

    public static void setBootstrapIterations(int iterations) {
        if (bootstrapIterationsProperty != null) {
            bootstrapIterationsProperty.set(iterations);
        }
    }

    public static double getBootstrapConfidence() {
        return bootstrapConfidenceProperty != null ? bootstrapConfidenceProperty.get() : DEFAULT_BOOTSTRAP_CONFIDENCE;
    }

    public static void setBootstrapConfidence(double confidence) {
        if (bootstrapConfidenceProperty != null) {
            bootstrapConfidenceProperty.set(confidence);
        }
    }

    /**
     * Resets all preferences to their default values.
     */
    public static void resetToDefaults() {
        setPositiveClass(DEFAULT_POSITIVE_CLASS);
        setNegativePrefix(DEFAULT_NEGATIVE_PREFIX);
        setShowNormalized(DEFAULT_SHOW_NORMALIZED);
        setApplyToAllDetections(DEFAULT_APPLY_TO_ALL_DETECTIONS);
        logger.info("Confusion Matrix preferences reset to defaults");
    }
}
