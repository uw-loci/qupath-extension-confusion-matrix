package qupath.ext.confusionmatrix.analysis;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.ext.confusionmatrix.core.ClassDiscovery;
import qupath.ext.confusionmatrix.core.MultiClassConfusionMatrix;
import qupath.lib.images.ImageData;
import qupath.lib.objects.PathObject;
import qupath.lib.objects.PathObjectTools;
import qupath.lib.objects.classes.PathClass;
import qupath.lib.objects.hierarchy.PathObjectHierarchy;
import qupath.lib.roi.interfaces.ROI;

import java.awt.image.BufferedImage;
import java.util.*;

/**
 * Analyzes cell classifications against ground truth annotations
 * to produce a multi-class confusion matrix.
 * <p>
 * Ground truth is built in two passes: point annotations first (more specific),
 * then unlocked area annotations (broader). Cells already labeled by a point
 * are not relabeled by an area annotation. Locked annotations are skipped.
 * <p>
 * Supports any number of classes that exist in both cells and ground truth annotations.
 * Can handle both full composite class names (e.g., "Macrophage: FoxP3") and
 * split mode where multi-part classifications are analyzed separately.
 *
 * @author Michael Nelson
 * @author Kristin Gallik
 */
public class MultiClassAnalyzer {

    private static final Logger logger = LoggerFactory.getLogger(MultiClassAnalyzer.class);

    private final List<String> selectedClasses;
    private final boolean splitClassifications;
    private final boolean useAllDetections;

    /**
     * Creates a new analyzer with the specified classes to analyze.
     * Uses full composite class names by default.
     *
     * @param selectedClasses ordered list of class names to include in the matrix
     */
    public MultiClassAnalyzer(List<String> selectedClasses) {
        this(selectedClasses, false, false);
    }

    /**
     * Creates a new analyzer with the specified classes to analyze.
     *
     * @param selectedClasses ordered list of class names to include in the matrix
     * @param splitClassifications if true, multi-part classifications are split into components
     */
    public MultiClassAnalyzer(List<String> selectedClasses, boolean splitClassifications) {
        this(selectedClasses, splitClassifications, false);
    }

    /**
     * Creates a new analyzer with the specified classes to analyze.
     *
     * @param selectedClasses ordered list of class names to include in the matrix
     * @param splitClassifications if true, multi-part classifications are split into components
     * @param useAllDetections if true, all detection objects will be analyzed, not just cell objects
     */
    public MultiClassAnalyzer(List<String> selectedClasses, boolean splitClassifications, boolean useAllDetections) {
        this.selectedClasses = List.copyOf(selectedClasses);
        this.splitClassifications = splitClassifications;
        this.useAllDetections = useAllDetections;
    }

    /**
     * Builds a ground truth map linking each cell/detection to its ground truth class name.
     * <p>
     * Ground truth is built in two passes:
     * <ol>
     *   <li>Point annotations: each point labels the cell it falls within (first label wins)</li>
     *   <li>Area annotations (unlocked, non-point, classified): cells whose centroids fall
     *       inside the annotation inherit its class. Cells already labeled by a point are skipped.</li>
     * </ol>
     *
     * @param imageData           the image data containing cells and annotations
     * @param selectedClasses     ordered list of class names to include
     * @param splitClassifications if true, multi-part classifications are split into components
     * @param useAllDetections    if true, all detection objects are considered; otherwise only cells
     * @return map from PathObject to its ground truth class name, empty if no matches found
     */
    public static Map<PathObject, String> buildGroundTruthMap(
            ImageData<BufferedImage> imageData,
            List<String> selectedClasses,
            boolean splitClassifications,
            boolean useAllDetections) {

        Map<PathObject, String> groundTruthMap = new LinkedHashMap<>();

        if (imageData == null || selectedClasses.isEmpty()) {
            return groundTruthMap;
        }

        PathObjectHierarchy hierarchy = imageData.getHierarchy();

        // Get all cell/detection objects
        List<PathObject> cells = new ArrayList<>(useAllDetections
                ? hierarchy.getDetectionObjects()
                : hierarchy.getCellObjects());
        if (cells.isEmpty()) {
            return groundTruthMap;
        }

        // Build class name set for lookup
        Set<String> selectedClassSet = new HashSet<>(selectedClasses);

        // Track which cells have already been labeled (first label wins)
        Set<PathObject> labeledCells = new HashSet<>();

        // Pass 1: Point annotations (any lock state -- points are always intentional ground truth)
        List<PathObject> pointAnnotations = hierarchy.getAnnotationObjects().stream()
                .filter(obj -> obj.getROI() != null && obj.getROI().isPoint())
                .toList();

        for (PathObject annotation : pointAnnotations) {
            ROI roi = annotation.getROI();
            PathClass pathClass = annotation.getPathClass();

            // Get class name(s) based on split mode
            Set<String> classNames = ClassDiscovery.getAllClassNames(pathClass, splitClassifications);

            // Find which of our selected classes match
            String gtClassName = null;
            for (String className : classNames) {
                if (selectedClassSet.contains(className)) {
                    gtClassName = className;
                    break;
                }
            }

            if (gtClassName == null) {
                continue;
            }

            // For each point in this annotation
            for (var point : roi.getAllPoints()) {
                Collection<PathObject> objectsAtPoint = PathObjectTools.getObjectsForLocation(
                        hierarchy, point.getX(), point.getY(), 0, 0, -1);

                for (PathObject obj : objectsAtPoint) {
                    boolean isMatch = useAllDetections ? obj.isDetection() : obj.isCell();
                    if (isMatch && !labeledCells.contains(obj)) {
                        groundTruthMap.put(obj, gtClassName);
                        labeledCells.add(obj);
                        break;
                    }
                }
            }
        }

        // Pass 2: Area annotations (unlocked, non-point, classified)
        // Cells whose centroids fall inside the annotation inherit its class.
        // Cells already labeled by a point annotation are not relabeled.
        List<PathObject> areaAnnotations = hierarchy.getAnnotationObjects().stream()
                .filter(obj -> obj.getROI() != null
                        && !obj.getROI().isPoint()
                        && !obj.isLocked()
                        && obj.getPathClass() != null)
                .toList();

        for (PathObject annotation : areaAnnotations) {
            ROI roi = annotation.getROI();
            PathClass pathClass = annotation.getPathClass();

            // Get class name(s) based on split mode
            Set<String> classNames = ClassDiscovery.getAllClassNames(pathClass, splitClassifications);

            // Find which of our selected classes match
            String gtClassName = null;
            for (String className : classNames) {
                if (selectedClassSet.contains(className)) {
                    gtClassName = className;
                    break;
                }
            }

            if (gtClassName == null) {
                continue;
            }

            for (PathObject cell : cells) {
                if (labeledCells.contains(cell)) continue;
                double cx = cell.getROI().getCentroidX();
                double cy = cell.getROI().getCentroidY();
                if (roi.contains(cx, cy)) {
                    groundTruthMap.put(cell, gtClassName);
                    labeledCells.add(cell);
                }
            }
        }

        return groundTruthMap;
    }

    /**
     * Analyzes cells against ground truth annotations to build a multi-class confusion matrix.
     *
     * @param imageData the image data containing cells and annotations
     * @return the computed confusion matrix, or null if analysis fails
     */
    public MultiClassConfusionMatrix analyze(ImageData<BufferedImage> imageData) {
        if (imageData == null) {
            logger.warn("Cannot analyze: imageData is null");
            return null;
        }

        if (selectedClasses.isEmpty()) {
            logger.warn("Cannot analyze: no classes selected");
            return null;
        }

        PathObjectHierarchy hierarchy = imageData.getHierarchy();

        // Get all cell/detection objects
        List<PathObject> cells = new ArrayList<>(useAllDetections ? hierarchy.getDetectionObjects() : hierarchy.getCellObjects());
        if (cells.isEmpty()) {
            String objectType = useAllDetections ? "detections" : "cells";
            logger.warn("No {} found in image", objectType);
            return null;
        }

        String objectType = useAllDetections ? "detections" : "cells";
        logger.info("Analyzing {} {} for {} classes (split={})", cells.size(), objectType, selectedClasses.size(), splitClassifications);

        // Build ground truth using the shared static method
        Map<PathObject, String> groundTruthMap = buildGroundTruthMap(
                imageData, selectedClasses, splitClassifications, useAllDetections);

        if (groundTruthMap.isEmpty()) {
            // Check if the issue is no ground truth annotations at all
            boolean hasGroundTruth = hierarchy.getAnnotationObjects().stream()
                    .anyMatch(obj -> {
                        if (obj.getROI() == null) return false;
                        if (obj.getROI().isPoint()) return true;
                        return !obj.isLocked() && obj.getPathClass() != null;
                    });
            if (!hasGroundTruth) {
                logger.warn("No ground truth annotations found");
            } else {
                logger.warn("No ground truth matches found for selected classes");
            }
            return null;
        }

        // Build class name to index map
        Map<String, Integer> classIndex = new HashMap<>();
        for (int i = 0; i < selectedClasses.size(); i++) {
            classIndex.put(selectedClasses.get(i), i);
        }

        // Convert groundTruthMap to index-based array for matrix construction
        int[] groundTruth = new int[cells.size()];
        Arrays.fill(groundTruth, -1);

        int labeledCount = 0;
        for (int cellIdx = 0; cellIdx < cells.size(); cellIdx++) {
            PathObject cell = cells.get(cellIdx);
            String gtClass = groundTruthMap.get(cell);
            if (gtClass != null) {
                Integer idx = classIndex.get(gtClass);
                if (idx != null) {
                    groundTruth[cellIdx] = idx;
                    labeledCount++;
                }
            }
        }

        logger.info("Labeled {} cells with ground truth", labeledCount);

        // Collect all prediction classes from labeled cells
        // This ensures cells with ground truth but prediction classes not in selectedClasses are still counted
        Set<String> additionalPredictionClasses = new TreeSet<>();
        for (int cellIdx = 0; cellIdx < cells.size(); cellIdx++) {
            if (groundTruth[cellIdx] != -1) {
                PathObject cell = cells.get(cellIdx);
                PathClass predClass = cell.getPathClass();
                Set<String> predClassNames = ClassDiscovery.getAllClassNames(predClass, splitClassifications);

                for (String className : predClassNames) {
                    if (!classIndex.containsKey(className)) {
                        additionalPredictionClasses.add(className);
                    }
                }
            }
        }

        // Build effective class list: selectedClasses + any additional prediction classes from labeled cells
        List<String> effectiveClasses;
        Map<String, Integer> effectiveClassIndex;

        if (additionalPredictionClasses.isEmpty()) {
            effectiveClasses = selectedClasses;
            effectiveClassIndex = classIndex;
        } else {
            // Expand class list to include prediction classes found in labeled cells
            effectiveClasses = new ArrayList<>(selectedClasses);
            effectiveClasses.addAll(additionalPredictionClasses);
            effectiveClassIndex = new HashMap<>();
            for (int i = 0; i < effectiveClasses.size(); i++) {
                effectiveClassIndex.put(effectiveClasses.get(i), i);
            }
            logger.warn("Added {} prediction classes from labeled cells that had no ground truth points: {}",
                    additionalPredictionClasses.size(), additionalPredictionClasses);
            logger.warn("Metrics may differ if these classes are excluded. " +
                    "Consider adding ground truth points for these classes for consistent analysis.");
        }

        // Build confusion matrix with effective class list
        int n = effectiveClasses.size();
        int[][] matrix = new int[n][n];
        List<List<List<Integer>>> cellIndices = new ArrayList<>();

        // Initialize cell indices structure
        for (int i = 0; i < n; i++) {
            List<List<Integer>> row = new ArrayList<>();
            for (int j = 0; j < n; j++) {
                row.add(new ArrayList<>());
            }
            cellIndices.add(row);
        }

        int unlabeled = 0;

        for (int cellIdx = 0; cellIdx < cells.size(); cellIdx++) {
            PathObject cell = cells.get(cellIdx);
            int actualClassIdx = groundTruth[cellIdx];

            if (actualClassIdx == -1) {
                unlabeled++;
                continue;
            }

            // Get predicted class name(s) based on split mode
            PathClass predClass = cell.getPathClass();
            Set<String> predClassNames = ClassDiscovery.getAllClassNames(predClass, splitClassifications);

            // Find which of our effective classes match
            Integer predClassIdx = null;
            for (String className : predClassNames) {
                predClassIdx = effectiveClassIndex.get(className);
                if (predClassIdx != null) {
                    break; // Use the first matching class
                }
            }

            if (predClassIdx == null) {
                // This shouldn't happen now since we expanded the class list
                logger.warn("Unexpected: labeled cell has prediction class not in effective classes");
                unlabeled++;
                continue;
            }

            // Update matrix
            matrix[actualClassIdx][predClassIdx]++;
            cellIndices.get(actualClassIdx).get(predClassIdx).add(cellIdx);
        }

        MultiClassConfusionMatrix result = new MultiClassConfusionMatrix(
                effectiveClasses, matrix, cellIndices, unlabeled, cells.size());

        logger.info("Analysis complete: {}", result);
        return result;
    }

    /**
     * Gets a list of cells for a specific matrix position.
     * Uses cell objects only.
     *
     * @param imageData the image data
     * @param matrix the confusion matrix
     * @param actualIndex row index (actual class)
     * @param predictedIndex column index (predicted class)
     * @return list of PathObjects for this matrix cell
     */
    public static List<PathObject> getCellsForPosition(
            ImageData<BufferedImage> imageData,
            MultiClassConfusionMatrix matrix,
            int actualIndex, int predictedIndex) {
        return getCellsForPosition(imageData, matrix, actualIndex, predictedIndex, false);
    }

    /**
     * Gets a list of cells/detections for a specific matrix position.
     *
     * @param imageData the image data
     * @param matrix the confusion matrix
     * @param actualIndex row index (actual class)
     * @param predictedIndex column index (predicted class)
     * @param useAllDetections if true, uses all detections; if false, uses only cell objects
     * @return list of PathObjects for this matrix cell
     */
    public static List<PathObject> getCellsForPosition(
            ImageData<BufferedImage> imageData,
            MultiClassConfusionMatrix matrix,
            int actualIndex, int predictedIndex,
            boolean useAllDetections) {

        List<PathObject> cells = new ArrayList<>(useAllDetections
                ? imageData.getHierarchy().getDetectionObjects()
                : imageData.getHierarchy().getCellObjects());
        List<Integer> indices = matrix.getCellIndices(actualIndex, predictedIndex);

        List<PathObject> result = new ArrayList<>();
        for (int idx : indices) {
            if (idx >= 0 && idx < cells.size()) {
                result.add(cells.get(idx));
            }
        }
        return result;
    }
}
