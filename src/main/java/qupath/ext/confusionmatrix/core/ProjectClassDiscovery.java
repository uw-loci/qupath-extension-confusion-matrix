package qupath.ext.confusionmatrix.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.lib.images.ImageData;
import qupath.lib.projects.Project;
import qupath.lib.projects.ProjectImageEntry;

import java.awt.image.BufferedImage;
import java.util.*;
import java.util.function.Consumer;

/**
 * Discovers and aggregates classification classes across multiple project images.
 * <p>
 * This utility scans selected images in a project to find:
 * <ul>
 *   <li>Union of all classes (classes present in ANY image)</li>
 *   <li>Intersection of classes (classes present in ALL images)</li>
 *   <li>Per-image class availability</li>
 * </ul>
 * <p>
 * For project-wide confusion matrix analysis, the union is typically used
 * so that all classes are included even if not present in every image.
 *
 * @author Michael Nelson
 * @author Kristin Gallik
 */
public class ProjectClassDiscovery {

    private static final Logger logger = LoggerFactory.getLogger(ProjectClassDiscovery.class);

    private final Map<ProjectImageEntry<?>, ClassDiscovery> perImageDiscovery;
    private final Set<String> unionClasses;
    private final Set<String> intersectionClasses;
    private final Set<String> unionCellOnlyClasses;
    private final Set<String> unionPointOnlyClasses;
    private final boolean splitClassifications;
    private final boolean useAllDetections;
    private final boolean hasNullClassifications;
    private final boolean hasIgnoreClassifications;

    /**
     * Creates a ProjectClassDiscovery result.
     */
    private ProjectClassDiscovery(Map<ProjectImageEntry<?>, ClassDiscovery> perImageDiscovery,
                                  Set<String> unionClasses,
                                  Set<String> intersectionClasses,
                                  Set<String> unionCellOnlyClasses,
                                  Set<String> unionPointOnlyClasses,
                                  boolean splitClassifications,
                                  boolean useAllDetections,
                                  boolean hasNullClassifications,
                                  boolean hasIgnoreClassifications) {
        this.perImageDiscovery = Collections.unmodifiableMap(new LinkedHashMap<>(perImageDiscovery));
        this.unionClasses = Collections.unmodifiableSet(new TreeSet<>(unionClasses));
        this.intersectionClasses = Collections.unmodifiableSet(new TreeSet<>(intersectionClasses));
        this.unionCellOnlyClasses = Collections.unmodifiableSet(new TreeSet<>(unionCellOnlyClasses));
        this.unionPointOnlyClasses = Collections.unmodifiableSet(new TreeSet<>(unionPointOnlyClasses));
        this.splitClassifications = splitClassifications;
        this.useAllDetections = useAllDetections;
        this.hasNullClassifications = hasNullClassifications;
        this.hasIgnoreClassifications = hasIgnoreClassifications;
    }

    /**
     * Discovers classes across all images in a project.
     *
     * @param project the QuPath project
     * @param entries the image entries to analyze
     * @param splitClassifications whether to split composite classifications
     * @param progressCallback optional callback for progress updates (0.0 to 1.0)
     * @return the discovery result, or null if no entries provided
     */
    public static ProjectClassDiscovery discover(Project<?> project,
                                                  List<ProjectImageEntry<?>> entries,
                                                  boolean splitClassifications,
                                                  Consumer<Double> progressCallback) {
        return discover(project, entries, splitClassifications, false, progressCallback);
    }

    /**
     * Discovers classes across all images in a project.
     *
     * @param project the QuPath project
     * @param entries the image entries to analyze
     * @param splitClassifications whether to split composite classifications
     * @param useAllDetections if true, all detection objects will be analyzed, not just cell objects
     * @param progressCallback optional callback for progress updates (0.0 to 1.0)
     * @return the discovery result, or null if no entries provided
     */
    public static ProjectClassDiscovery discover(Project<?> project,
                                                  List<ProjectImageEntry<?>> entries,
                                                  boolean splitClassifications,
                                                  boolean useAllDetections,
                                                  Consumer<Double> progressCallback) {
        return discover(project, entries, splitClassifications, useAllDetections, progressCallback, Map.of());
    }

    /**
     * Discovers classes across images in a project, reading an image that is open in a viewer
     * from the viewer.
     *
     * @param project the QuPath project
     * @param entries the image entries to analyze
     * @param splitClassifications whether to split composite classifications
     * @param useAllDetections if true, all detection objects will be analyzed, not just cell objects
     * @param progressCallback optional callback for progress updates (0.0 to 1.0)
     * @param openImages image data of the entries open in a viewer, by entry ID; these are used
     *                   in place of the saved data, so unsaved changes count
     * @return the discovery result, or null if no entries provided
     */
    public static ProjectClassDiscovery discover(Project<?> project,
                                                  List<ProjectImageEntry<?>> entries,
                                                  boolean splitClassifications,
                                                  boolean useAllDetections,
                                                  Consumer<Double> progressCallback,
                                                  Map<String, ImageData<BufferedImage>> openImages) {
        if (entries == null || entries.isEmpty()) {
            logger.warn("No image entries provided for class discovery");
            return null;
        }

        Map<ProjectImageEntry<?>, ClassDiscovery> discoveries = new LinkedHashMap<>();
        Set<String> union = new TreeSet<>();
        Set<String> intersection = null;
        Set<String> cellOnly = new TreeSet<>();
        Set<String> groundTruthOnly = new TreeSet<>();
        boolean foundNull = false;
        boolean foundIgnore = false;

        int processed = 0;
        int total = entries.size();

        for (ProjectImageEntry<?> entry : entries) {
            try {
                // Load image data (only hierarchy, no pixel data needed)
                ImageData<BufferedImage> open = openImages.get(entry.getID());
                @SuppressWarnings("unchecked")
                ImageData<BufferedImage> imageData = open != null ? open
                        : (ImageData<BufferedImage>) entry.readImageData();

                if (imageData != null) {
                    ClassDiscovery cd = ClassDiscovery.discover(imageData, splitClassifications, useAllDetections);
                    discoveries.put(entry, cd);

                    if (cd != null) {
                        // Union: add all matching classes
                        union.addAll(cd.getMatchingClasses());

                        // Track cell-only and ground-truth-only across all images
                        cellOnly.addAll(cd.getCellOnlyClasses());
                        groundTruthOnly.addAll(cd.getGroundTruthOnlyClasses());

                        // Track null and Ignore* classifications across all images
                        if (cd.hasNullClassifications()) {
                            foundNull = true;
                        }
                        if (cd.hasIgnoreClassifications()) {
                            foundIgnore = true;
                        }

                        // Intersection: keep only classes present in all images
                        if (intersection == null) {
                            intersection = new TreeSet<>(cd.getMatchingClasses());
                        } else {
                            intersection.retainAll(cd.getMatchingClasses());
                        }
                    }
                }
            } catch (Exception e) {
                logger.warn("Error discovering classes for {}: {}", entry.getImageName(), e.getMessage());
            }

            processed++;
            if (progressCallback != null) {
                progressCallback.accept((double) processed / total);
            }
        }

        if (intersection == null) {
            intersection = new TreeSet<>();
        }

        // Remove classes that matched in any image from cell-only and ground-truth-only
        cellOnly.removeAll(union);
        groundTruthOnly.removeAll(union);

        String objectType = useAllDetections ? "detection" : "cell";
        logger.info("Project class discovery complete ({} mode): {} union classes, {} intersection classes from {} images",
                objectType, union.size(), intersection.size(), discoveries.size());
        if (foundNull || foundIgnore) {
            logger.info("Found null/Ignore* classifications across project: null={}, Ignore*={}", foundNull, foundIgnore);
        }

        return new ProjectClassDiscovery(discoveries, union, intersection, cellOnly, groundTruthOnly,
                splitClassifications, useAllDetections, foundNull, foundIgnore);
    }

    /**
     * Discovers classes across all images in a project without progress callback.
     */
    public static ProjectClassDiscovery discover(Project<?> project,
                                                  List<ProjectImageEntry<?>> entries,
                                                  boolean splitClassifications) {
        return discover(project, entries, splitClassifications, false, null);
    }

    /**
     * Discovers classes across all images in a project without progress callback.
     */
    public static ProjectClassDiscovery discover(Project<?> project,
                                                  List<ProjectImageEntry<?>> entries,
                                                  boolean splitClassifications,
                                                  boolean useAllDetections) {
        return discover(project, entries, splitClassifications, useAllDetections, null);
    }

    /**
     * Returns whether split classifications mode was used.
     * @return true if composite classifications were split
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
     * Returns the per-image class discovery results.
     * @return unmodifiable map of entry to class discovery
     */
    public Map<ProjectImageEntry<?>, ClassDiscovery> getPerImageDiscovery() {
        return perImageDiscovery;
    }

    /**
     * Returns the union of all matching classes across all images.
     * <p>
     * This includes any class that appears in both cells and ground truth annotations
     * in at least one image.
     *
     * @return sorted set of union class names
     */
    public Set<String> getUnionClasses() {
        return unionClasses;
    }

    /**
     * Returns the intersection of matching classes across all images.
     * <p>
     * This includes only classes that appear in both cells and ground truth annotations
     * in ALL analyzed images.
     *
     * @return sorted set of intersection class names
     */
    public Set<String> getIntersectionClasses() {
        return intersectionClasses;
    }

    /**
     * Returns classes found on cells but never matched to ground truth in the same image.
     * A class can appear in both this set and {@link #getGroundTruthOnlyClasses()} when it is
     * predicted in one image and annotated in another.
     * @return sorted set of cell-only class names
     */
    public Set<String> getCellOnlyClasses() {
        return unionCellOnlyClasses;
    }

    /**
     * Returns classes found in ground truth but never matched to cells in the same image.
     * A class can appear in both this set and {@link #getCellOnlyClasses()} when it is
     * annotated in one image and predicted in another.
     * @return sorted set of ground-truth-only class names
     */
    public Set<String> getGroundTruthOnlyClasses() {
        return unionPointOnlyClasses;
    }

    /**
     * Returns an ordered list of union classes for matrix display.
     * @return list of class names in alphabetical order
     */
    public List<String> getUnionClassList() {
        return new ArrayList<>(unionClasses);
    }

    /**
     * Checks if there are any matching classes across the project.
     * @return true if at least one class is matched in some image
     */
    public boolean hasMatchingClasses() {
        return !unionClasses.isEmpty();
    }

    /**
     * Checks if there are any mismatched classes (warnings).
     * @return true if there are cell-only or ground-truth-only classes
     */
    public boolean hasWarnings() {
        return !unionCellOnlyClasses.isEmpty() || !unionPointOnlyClasses.isEmpty();
    }

    /**
     * Gets the number of images successfully analyzed.
     * @return count of images with class discovery results
     */
    public int getAnalyzedImageCount() {
        return perImageDiscovery.size();
    }

    /**
     * Checks if a specific class is present in a specific image.
     *
     * @param entry the image entry
     * @param className the class name to check
     * @return true if the class is present in this image's matching classes
     */
    public boolean isClassPresentInImage(ProjectImageEntry<?> entry, String className) {
        ClassDiscovery cd = perImageDiscovery.get(entry);
        return cd != null && cd.getMatchingClasses().contains(className);
    }

    /**
     * Gets the class discovery result for a specific image.
     *
     * @param entry the image entry
     * @return the class discovery for that image, or null if not analyzed
     */
    public ClassDiscovery getDiscoveryForImage(ProjectImageEntry<?> entry) {
        return perImageDiscovery.get(entry);
    }

    /**
     * Returns whether any null (unclassified) objects were encountered across the project.
     * @return true if null PathClass was found in any image
     */
    public boolean hasNullClassifications() {
        return hasNullClassifications;
    }

    /**
     * Returns whether any Ignore* classifications were encountered across the project.
     * These are treated as equivalent to null/None.
     * @return true if Ignore* classifications were found in any image
     */
    public boolean hasIgnoreClassifications() {
        return hasIgnoreClassifications;
    }

    /**
     * Returns whether the "None" class includes consolidated null and/or Ignore* classifications.
     * When true, a warning should be displayed to users that these are treated as equivalent.
     * @return true if either null or Ignore* classifications were found in any image
     */
    public boolean hasNoneClassConsolidation() {
        return hasNullClassifications || hasIgnoreClassifications;
    }

    /**
     * Returns whether the "None" class includes BOTH null AND Ignore* classifications.
     * This indicates both types were encountered and consolidated across the project.
     * @return true if both null and Ignore* classifications were found
     */
    public boolean hasNullAndIgnoreConsolidation() {
        return hasNullClassifications && hasIgnoreClassifications;
    }

    @Override
    public String toString() {
        return String.format("ProjectClassDiscovery[images=%d, unionClasses=%d, intersectionClasses=%d, split=%s, allDetections=%s, null=%s, ignore=%s]",
                perImageDiscovery.size(), unionClasses.size(), intersectionClasses.size(),
                splitClassifications, useAllDetections, hasNullClassifications, hasIgnoreClassifications);
    }
}
