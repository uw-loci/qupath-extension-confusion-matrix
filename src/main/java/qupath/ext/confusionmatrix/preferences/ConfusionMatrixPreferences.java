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
public class ConfusionMatrixPreferences {

    private static final Logger logger = LoggerFactory.getLogger(ConfusionMatrixPreferences.class);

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
    private static final double DEFAULT_OUTLIER_MIN_GAP = 0.05;

    // Properties - initialized on first call to installPreferences()
    private static StringProperty positiveClassProperty;
    private static StringProperty negativePrefixProperty;
    private static BooleanProperty showNormalizedProperty;
    private static BooleanProperty applyToAllDetectionsProperty;
    private static DoubleProperty dialogWidthProperty;
    private static DoubleProperty dialogHeightProperty;
    private static IntegerProperty bootstrapIterationsProperty;
    private static DoubleProperty bootstrapConfidenceProperty;
    private static DoubleProperty outlierMinGapProperty;

    private ConfusionMatrixPreferences() {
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

        outlierMinGapProperty = PathPrefs.createPersistentPreference(
                PREFIX + "outlierMinGap", DEFAULT_OUTLIER_MIN_GAP);

        logger.info("Confusion Matrix preferences installed");
    }

    // === Property accessors (for UI binding) ===

    /** @return the persistent positive-class name property (not read by the dialogs); null before installPreferences() */
    public static StringProperty positiveClassProperty() {
        return positiveClassProperty;
    }

    /** @return the persistent negative-prefix property (not read by the dialogs); null before installPreferences() */
    public static StringProperty negativePrefixProperty() {
        return negativePrefixProperty;
    }

    /** @return the persistent show-normalized property (not read by the dialogs); null before installPreferences() */
    public static BooleanProperty showNormalizedProperty() {
        return showNormalizedProperty;
    }

    /** @return the persistent "apply to all detections" property; null before installPreferences() */
    public static BooleanProperty applyToAllDetectionsProperty() {
        return applyToAllDetectionsProperty;
    }

    /** @return the persistent dialog width property; null before installPreferences() */
    public static DoubleProperty dialogWidthProperty() {
        return dialogWidthProperty;
    }

    /** @return the persistent dialog height property; null before installPreferences() */
    public static DoubleProperty dialogHeightProperty() {
        return dialogHeightProperty;
    }

    // === Convenience value getters ===

    /** @return the saved positive-class name, or the default before installPreferences() */
    public static String getPositiveClass() {
        return positiveClassProperty != null ? positiveClassProperty.get() : DEFAULT_POSITIVE_CLASS;
    }

    /** @param className positive-class name to save; ignored before installPreferences() */
    public static void setPositiveClass(String className) {
        if (positiveClassProperty != null) {
            positiveClassProperty.set(className);
        }
    }

    /** @return the saved negative prefix, or the default before installPreferences() */
    public static String getNegativePrefix() {
        return negativePrefixProperty != null ? negativePrefixProperty.get() : DEFAULT_NEGATIVE_PREFIX;
    }

    /** @param prefix negative prefix to save; ignored before installPreferences() */
    public static void setNegativePrefix(String prefix) {
        if (negativePrefixProperty != null) {
            negativePrefixProperty.set(prefix);
        }
    }

    /** @return the saved show-normalized flag, or the default before installPreferences() */
    public static boolean isShowNormalized() {
        return showNormalizedProperty != null ? showNormalizedProperty.get() : DEFAULT_SHOW_NORMALIZED;
    }

    /** @param normalized show-normalized flag to save; ignored before installPreferences() */
    public static void setShowNormalized(boolean normalized) {
        if (showNormalizedProperty != null) {
            showNormalizedProperty.set(normalized);
        }
    }

    /** @return true to analyze all detections rather than cells only; the default before installPreferences() */
    public static boolean isApplyToAllDetections() {
        return applyToAllDetectionsProperty != null ? applyToAllDetectionsProperty.get() : DEFAULT_APPLY_TO_ALL_DETECTIONS;
    }

    /** @param applyToAll true to analyze all detections; ignored before installPreferences() */
    public static void setApplyToAllDetections(boolean applyToAll) {
        if (applyToAllDetectionsProperty != null) {
            applyToAllDetectionsProperty.set(applyToAll);
        }
    }

    /** @return the saved dialog width in pixels, or the default before installPreferences() */
    public static double getDialogWidth() {
        return dialogWidthProperty != null ? dialogWidthProperty.get() : DEFAULT_DIALOG_WIDTH;
    }

    /** @param width dialog width in pixels to save; ignored before installPreferences() */
    public static void setDialogWidth(double width) {
        if (dialogWidthProperty != null) {
            dialogWidthProperty.set(width);
        }
    }

    /** @return the saved dialog height in pixels, or the default before installPreferences() */
    public static double getDialogHeight() {
        return dialogHeightProperty != null ? dialogHeightProperty.get() : DEFAULT_DIALOG_HEIGHT;
    }

    /** @param height dialog height in pixels to save; ignored before installPreferences() */
    public static void setDialogHeight(double height) {
        if (dialogHeightProperty != null) {
            dialogHeightProperty.set(height);
        }
    }

    // === Bootstrap preferences ===

    /** @return the persistent bootstrap iteration count property; null before installPreferences() */
    public static IntegerProperty bootstrapIterationsProperty() {
        return bootstrapIterationsProperty;
    }

    /** @return the persistent bootstrap confidence level property; null before installPreferences() */
    public static DoubleProperty bootstrapConfidenceProperty() {
        return bootstrapConfidenceProperty;
    }

    /** @return the saved number of bootstrap iterations, or the default before installPreferences() */
    public static int getBootstrapIterations() {
        return bootstrapIterationsProperty != null ? bootstrapIterationsProperty.get() : DEFAULT_BOOTSTRAP_ITERATIONS;
    }

    /** @param iterations number of bootstrap iterations to save; ignored before installPreferences() */
    public static void setBootstrapIterations(int iterations) {
        if (bootstrapIterationsProperty != null) {
            bootstrapIterationsProperty.set(iterations);
        }
    }

    /**
     * @return the property holding the smallest distance below the mean of the images that
     *         can flag an image as an outlier
     */
    public static DoubleProperty outlierMinGapProperty() {
        return outlierMinGapProperty;
    }

    /**
     * @return the smallest distance below the mean of the images that can flag an outlier
     */
    public static double getOutlierMinGap() {
        return outlierMinGapProperty != null ? outlierMinGapProperty.get() : DEFAULT_OUTLIER_MIN_GAP;
    }

    /** @return the saved bootstrap confidence level (0-1), or the default before installPreferences() */
    public static double getBootstrapConfidence() {
        return bootstrapConfidenceProperty != null ? bootstrapConfidenceProperty.get() : DEFAULT_BOOTSTRAP_CONFIDENCE;
    }

    /** @param confidence confidence level (0-1) to save; ignored before installPreferences() */
    public static void setBootstrapConfidence(double confidence) {
        if (bootstrapConfidenceProperty != null) {
            bootstrapConfidenceProperty.set(confidence);
        }
    }
}
