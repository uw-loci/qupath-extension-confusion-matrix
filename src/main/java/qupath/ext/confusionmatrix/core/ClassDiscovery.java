package qupath.ext.confusionmatrix.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.lib.images.ImageData;
import qupath.lib.objects.PathObject;
import qupath.lib.objects.classes.PathClass;

import java.awt.image.BufferedImage;
import java.util.*;

/**
 * Discovers and categorizes classification classes from cells and ground truth annotations.
 * <p>
 * Ground truth annotations include:
 * <ul>
 *   <li>Point annotations (any lock state -- points are always intentional ground truth)</li>
 *   <li>Area annotations (unlocked, non-point, with a non-null PathClass)</li>
 * </ul>
 * <p>
 * This utility identifies:
 * <ul>
 *   <li>Classes present in both cells and ground truth annotations (usable for confusion matrix)</li>
 *   <li>Classes only in cells (predictions without ground truth)</li>
 *   <li>Classes only in ground truth annotations (ground truth without predictions)</li>
 * </ul>
 * <p>
 * Supports both full composite class names (e.g., "Macrophage: FoxP3") and split
 * mode where multi-part classifications are treated as separate classes.
 * <p>
 * Note: Unclassified objects (null PathClass) and "Ignore*" classifications are both
 * represented as "None". This matches QuPath's treatment of Ignore* as essentially
 * unclassified for analysis purposes.
 *
 * @author Michael Nelson
 * @author Kristin Gallik
 */
public class ClassDiscovery {

    private static final Logger logger = LoggerFactory.getLogger(ClassDiscovery.class);

    /**
     * The name used to represent unclassified objects (null PathClass) and Ignore* classes.
     * This matches QuPath's display of unclassified objects.
     */
    public static final String NONE_CLASS = "None";

    /**
     * The prefix used by QuPath for "Ignore" classifications.
     * Classes starting with this prefix are treated as equivalent to unclassified (None).
     */
    public static final String IGNORE_PREFIX = "Ignore";

    private final Set<String> cellClasses;
    private final Set<String> groundTruthClasses;
    private final Set<String> matchingClasses;
    private final Set<String> cellOnlyClasses;
    private final Set<String> groundTruthOnlyClasses;
    private final boolean splitClassifications;
    private final boolean useAllDetections;
    private final boolean hasNullClassifications;
    private final boolean hasIgnoreClassifications;

    /**
     * Creates a ClassDiscovery result with the discovered classes.
     */
    private ClassDiscovery(Set<String> cellClasses, Set<String> groundTruthClasses, boolean splitClassifications,
                           boolean useAllDetections, boolean hasNullClassifications, boolean hasIgnoreClassifications) {
        this.cellClasses = Collections.unmodifiableSet(new TreeSet<>(cellClasses));
        this.groundTruthClasses = Collections.unmodifiableSet(new TreeSet<>(groundTruthClasses));
        this.splitClassifications = splitClassifications;
        this.useAllDetections = useAllDetections;
        this.hasNullClassifications = hasNullClassifications;
        this.hasIgnoreClassifications = hasIgnoreClassifications;

        // Find matching classes (intersection)
        Set<String> matching = new TreeSet<>(cellClasses);
        matching.retainAll(groundTruthClasses);
        this.matchingClasses = Collections.unmodifiableSet(matching);

        // Find cell-only classes
        Set<String> cellOnly = new TreeSet<>(cellClasses);
        cellOnly.removeAll(groundTruthClasses);
        this.cellOnlyClasses = Collections.unmodifiableSet(cellOnly);

        // Find ground-truth-only classes
        Set<String> gtOnly = new TreeSet<>(groundTruthClasses);
        gtOnly.removeAll(cellClasses);
        this.groundTruthOnlyClasses = Collections.unmodifiableSet(gtOnly);
    }

    /**
     * Discovers classes from the given image data using full composite class names.
     *
     * @param imageData the image data to analyze
     * @return ClassDiscovery result, or null if imageData is null
     */
    public static ClassDiscovery discover(ImageData<BufferedImage> imageData) {
        return discover(imageData, false, false);
    }

    /**
     * Discovers classes from the given image data.
     *
     * @param imageData the image data to analyze
     * @param splitClassifications if true, multi-part classifications like "Class1: Class2"
     *                             will be split into separate classes; if false, full names are used
     * @return ClassDiscovery result, or null if imageData is null
     */
    public static ClassDiscovery discover(ImageData<BufferedImage> imageData, boolean splitClassifications) {
        return discover(imageData, splitClassifications, false);
    }

    /**
     * Discovers classes from the given image data.
     *
     * @param imageData the image data to analyze
     * @param splitClassifications if true, multi-part classifications like "Class1: Class2"
     *                             will be split into separate classes; if false, full names are used
     * @param useAllDetections if true, all detection objects will be counted, not just cell objects
     * @return ClassDiscovery result, or null if imageData is null
     */
    public static ClassDiscovery discover(ImageData<BufferedImage> imageData, boolean splitClassifications,
                                          boolean useAllDetections) {
        if (imageData == null) {
            logger.warn("Cannot discover classes: imageData is null");
            return null;
        }

        var hierarchy = imageData.getHierarchy();

        // Track if we encounter null or Ignore* classifications
        boolean[] foundNull = {false};
        boolean[] foundIgnore = {false};

        // Get detection/cell classes (including "None" for unclassified and Ignore* objects)
        Set<String> cellClasses = new HashSet<>();
        var detectionObjects = useAllDetections ? hierarchy.getDetectionObjects() : hierarchy.getCellObjects();
        for (PathObject detection : detectionObjects) {
            PathClass pc = detection.getPathClass();
            addClassNames(cellClasses, pc, splitClassifications, foundNull, foundIgnore);
        }

        // Get ground truth annotation classes:
        // - Point annotations (any lock state -- points are always intentional ground truth)
        // - Area annotations that are unlocked and have a non-null PathClass
        Set<String> groundTruthClasses = new HashSet<>();
        for (PathObject annotation : hierarchy.getAnnotationObjects()) {
            if (annotation.getROI() == null) continue;

            boolean isPoint = annotation.getROI().isPoint();
            boolean isUnlockedArea = !isPoint && !annotation.isLocked() && annotation.getPathClass() != null;

            if (isPoint || isUnlockedArea) {
                PathClass pc = annotation.getPathClass();
                addClassNames(groundTruthClasses, pc, splitClassifications, foundNull, foundIgnore);
            }
        }

        String objectType = useAllDetections ? "detection" : "cell";
        logger.info("Discovered {} {} classes (split={}): {}", cellClasses.size(), objectType, splitClassifications, cellClasses);
        logger.info("Discovered {} ground truth classes (split={}): {}", groundTruthClasses.size(), splitClassifications, groundTruthClasses);
        if (foundNull[0] || foundIgnore[0]) {
            logger.info("Found null/Ignore* classifications: null={}, Ignore*={}", foundNull[0], foundIgnore[0]);
        }

        return new ClassDiscovery(cellClasses, groundTruthClasses, splitClassifications, useAllDetections,
                foundNull[0], foundIgnore[0]);
    }

    /**
     * Adds class name(s) from a PathClass to the set, tracking null and Ignore* classifications.
     *
     * @param classSet the set to add to
     * @param pathClass the PathClass (may be null)
     * @param split if true, split multi-part classifications into components
     * @param foundNull array with single element, set to true if null classification encountered
     * @param foundIgnore array with single element, set to true if Ignore* classification encountered
     */
    private static void addClassNames(Set<String> classSet, PathClass pathClass, boolean split,
                                       boolean[] foundNull, boolean[] foundIgnore) {
        if (pathClass == null) {
            classSet.add(NONE_CLASS);
            foundNull[0] = true;
            return;
        }

        // Check if this is an Ignore* class (treat as None)
        String fullName = pathClass.toString();
        if (fullName != null && fullName.startsWith(IGNORE_PREFIX)) {
            classSet.add(NONE_CLASS);
            foundIgnore[0] = true;
            return;
        }

        if (split) {
            // Split mode: add each component of the class hierarchy
            // But first check if any component starts with "Ignore"
            PathClass current = pathClass;
            boolean hasIgnoreComponent = false;
            while (current != null) {
                String name = current.getName();
                if (name != null && name.startsWith(IGNORE_PREFIX)) {
                    hasIgnoreComponent = true;
                    foundIgnore[0] = true;
                    break;
                }
                current = current.getParentClass();
            }

            if (hasIgnoreComponent) {
                classSet.add(NONE_CLASS);
                return;
            }

            // No Ignore component, add all names
            current = pathClass;
            while (current != null) {
                String name = current.getName();
                if (name != null && !name.isEmpty()) {
                    classSet.add(name);
                }
                current = current.getParentClass();
            }
        } else {
            // Full name mode: use the complete class path (e.g., "Macrophage: FoxP3")
            if (fullName != null && !fullName.isEmpty()) {
                classSet.add(fullName);
            } else {
                classSet.add(NONE_CLASS);
                foundNull[0] = true;
            }
        }
    }

    /**
     * Gets the class name to use for a PathClass based on split mode.
     * Ignore* classifications are treated as None.
     *
     * @param pathClass the PathClass (may be null)
     * @param split if true, returns the leaf name only; if false, returns full name
     * @return the class name to use
     */
    public static String getClassName(PathClass pathClass, boolean split) {
        if (pathClass == null) {
            return NONE_CLASS;
        }

        // Check for Ignore* classification
        String fullName = pathClass.toString();
        if (fullName != null && fullName.startsWith(IGNORE_PREFIX)) {
            return NONE_CLASS;
        }

        if (split) {
            String name = pathClass.getName();
            // Check if this component starts with Ignore
            if (name != null && name.startsWith(IGNORE_PREFIX)) {
                return NONE_CLASS;
            }
            return (name != null && !name.isEmpty()) ? name : NONE_CLASS;
        } else {
            return (fullName != null && !fullName.isEmpty()) ? fullName : NONE_CLASS;
        }
    }

    /**
     * Gets all class names for a PathClass (for split mode matching).
     * In split mode, returns all components; in non-split mode, returns just the full name.
     * Ignore* classifications are treated as None.
     *
     * @param pathClass the PathClass (may be null)
     * @param split if true, returns all component names; if false, returns just full name
     * @return set of class names
     */
    public static Set<String> getAllClassNames(PathClass pathClass, boolean split) {
        Set<String> names = new HashSet<>();
        if (pathClass == null) {
            names.add(NONE_CLASS);
            return names;
        }

        // Check for Ignore* classification (full name)
        String fullName = pathClass.toString();
        if (fullName != null && fullName.startsWith(IGNORE_PREFIX)) {
            names.add(NONE_CLASS);
            return names;
        }

        if (split) {
            // Check if any component starts with Ignore
            PathClass current = pathClass;
            while (current != null) {
                String name = current.getName();
                if (name != null && name.startsWith(IGNORE_PREFIX)) {
                    // If any component is Ignore*, the whole thing becomes None
                    names.clear();
                    names.add(NONE_CLASS);
                    return names;
                }
                current = current.getParentClass();
            }

            // No Ignore component, add all names
            current = pathClass;
            while (current != null) {
                String name = current.getName();
                if (name != null && !name.isEmpty()) {
                    names.add(name);
                }
                current = current.getParentClass();
            }
        } else {
            if (fullName != null && !fullName.isEmpty()) {
                names.add(fullName);
            } else {
                names.add(NONE_CLASS);
            }
        }
        return names;
    }

    /**
     * Returns whether this discovery was performed with split classifications.
     * @return true if multi-part classifications were split into components
     */
    public boolean isSplitClassifications() {
        return splitClassifications;
    }

    /**
     * Returns whether this discovery was performed using all detections (vs just cell objects).
     * @return true if all detection objects were used, false if only cell objects
     */
    public boolean isUseAllDetections() {
        return useAllDetections;
    }

    /**
     * Returns all classes found in cell classifications.
     * @return sorted set of cell class names
     */
    public Set<String> getCellClasses() {
        return cellClasses;
    }

    /**
     * Returns all classes found in ground truth annotations (points and unlocked areas).
     * @return sorted set of ground truth class names
     */
    public Set<String> getGroundTruthClasses() {
        return groundTruthClasses;
    }

    /**
     * Returns classes that exist in BOTH cells and ground truth annotations.
     * These are the classes usable for confusion matrix analysis.
     * @return sorted set of matching class names
     */
    public Set<String> getMatchingClasses() {
        return matchingClasses;
    }

    /**
     * Returns classes that exist ONLY in cells (not in ground truth annotations).
     * These represent predictions without ground truth labels.
     * @return sorted set of cell-only class names
     */
    public Set<String> getCellOnlyClasses() {
        return cellOnlyClasses;
    }

    /**
     * Returns classes that exist ONLY in ground truth annotations (not in cells).
     * These represent ground truth labels without predictions.
     * @return sorted set of ground-truth-only class names
     */
    public Set<String> getGroundTruthOnlyClasses() {
        return groundTruthOnlyClasses;
    }

    /**
     * Returns an ordered list of matching classes for matrix display.
     * @return list of class names in alphabetical order
     */
    public List<String> getMatchingClassList() {
        return new ArrayList<>(matchingClasses);
    }

    /**
     * Checks if there are any matching classes for analysis.
     * @return true if at least one class exists in both cells and ground truth annotations
     */
    public boolean hasMatchingClasses() {
        return !matchingClasses.isEmpty();
    }

    /**
     * Checks if there are any warnings (mismatched classes).
     * @return true if there are cell-only or ground-truth-only classes
     */
    public boolean hasWarnings() {
        return !cellOnlyClasses.isEmpty() || !groundTruthOnlyClasses.isEmpty();
    }

    /**
     * Gets the number of matching classes.
     * @return count of classes usable for confusion matrix
     */
    public int getMatchingClassCount() {
        return matchingClasses.size();
    }

    /**
     * Returns whether any null (unclassified) objects were encountered.
     * @return true if null PathClass was found
     */
    public boolean hasNullClassifications() {
        return hasNullClassifications;
    }

    /**
     * Returns whether any Ignore* classifications were encountered.
     * These are treated as equivalent to null/None.
     * @return true if Ignore* classifications were found
     */
    public boolean hasIgnoreClassifications() {
        return hasIgnoreClassifications;
    }

    /**
     * Returns whether the "None" class includes consolidated null and/or Ignore* classifications.
     * When true, a warning should be displayed to users that these are treated as equivalent.
     * @return true if either null or Ignore* classifications were found
     */
    public boolean hasNoneClassConsolidation() {
        return hasNullClassifications || hasIgnoreClassifications;
    }

    /**
     * Returns whether the "None" class includes BOTH null AND Ignore* classifications.
     * This indicates both types were encountered and consolidated.
     * @return true if both null and Ignore* classifications were found
     */
    public boolean hasNullAndIgnoreConsolidation() {
        return hasNullClassifications && hasIgnoreClassifications;
    }

    @Override
    public String toString() {
        return String.format("ClassDiscovery[matching=%d, cellOnly=%d, gtOnly=%d, split=%s, allDetections=%s, null=%s, ignore=%s]",
                matchingClasses.size(), cellOnlyClasses.size(), groundTruthOnlyClasses.size(),
                splitClassifications, useAllDetections, hasNullClassifications, hasIgnoreClassifications);
    }
}
