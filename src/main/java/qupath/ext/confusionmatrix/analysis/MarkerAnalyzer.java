package qupath.ext.confusionmatrix.analysis;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.ext.confusionmatrix.core.ClassDiscovery;
import qupath.ext.confusionmatrix.core.MultiClassConfusionMatrix;
import qupath.lib.images.ImageData;
import qupath.lib.objects.PathObject;
import qupath.lib.objects.PathObjectTools;
import qupath.lib.objects.classes.PathClass;
import qupath.lib.objects.classes.PathClassTools;
import qupath.lib.objects.hierarchy.PathObjectHierarchy;

/**
 * Scores each component of a composite class (such as FoxP3 in "Macrophage: FoxP3")
 * as its own positive/negative call. Every labeled cell is scored for every marker:
 * a marker that is not a component of a class counts as negative.
 * Each marker gives a 2 x 2 matrix with classes "marker+" and "marker-".
 */
public final class MarkerAnalyzer {

    private static final Logger logger = LoggerFactory.getLogger(MarkerAnalyzer.class);

    private MarkerAnalyzer() {}

    /**
     * @param marker a component name
     * @return the positive class name, e.g. "FoxP3+"
     */
    public static String positive(String marker) {
        return marker + "+";
    }

    /**
     * @param marker a component name
     * @return the negative class name, e.g. "FoxP3-"
     */
    public static String negative(String marker) {
        return marker + "-";
    }

    /**
     * Returns the component names of a class, outermost first.
     *
     * @param pathClass a class, may be null
     * @return the component names; empty for null
     */
    public static Set<String> components(PathClass pathClass) {
        List<String> names = new ArrayList<>();
        for (PathClass pc = pathClass; pc != null && pc.getName() != null; pc = pc.getParentClass()) {
            names.add(0, pc.getName());
        }
        return new LinkedHashSet<>(names);
    }

    /**
     * Scores every marker for the cells or detections of an image.
     *
     * @param imageData the image
     * @param markers the component names to score
     * @param useAllDetections true to score all detections, false for cells only
     * @return one 2 x 2 matrix per marker, in the order given; empty if no cell has ground truth
     */
    public static Map<String, MultiClassConfusionMatrix> analyze(
            ImageData<BufferedImage> imageData, List<String> markers, boolean useAllDetections) {
        PathObjectHierarchy hierarchy = imageData.getHierarchy();
        List<PathObject> cells = new ArrayList<>(useAllDetections
                ? hierarchy.getDetectionObjects()
                : hierarchy.getCellObjects());
        Map<PathObject, PathClass> truth = groundTruthClasses(imageData, cells, useAllDetections);
        logger.info("Marker scoring: {} of {} objects have ground truth, {} markers",
                truth.size(), cells.size(), markers.size());
        return score(cells, truth, markers);
    }

    /**
     * Builds one 2 x 2 matrix per marker.
     *
     * @param cells all cells, in the order their indices refer to
     * @param truth ground-truth class of each labeled cell
     * @param markers the component names to score
     * @return one matrix per marker; empty if no cell has ground truth
     */
    public static Map<String, MultiClassConfusionMatrix> score(
            List<PathObject> cells, Map<PathObject, PathClass> truth, List<String> markers) {
        Map<String, MultiClassConfusionMatrix> result = new LinkedHashMap<>();
        if (truth.isEmpty()) {
            return result;
        }
        for (String marker : markers) {
            int[][] counts = new int[2][2];
            List<List<List<Integer>>> indices = List.of(
                    List.of(new ArrayList<>(), new ArrayList<>()),
                    List.of(new ArrayList<>(), new ArrayList<>()));
            int unlabeled = 0;
            for (int i = 0; i < cells.size(); i++) {
                PathObject cell = cells.get(i);
                PathClass gt = truth.get(cell);
                if (gt == null) {
                    unlabeled++;
                    continue;
                }
                int actual = components(gt).contains(marker) ? 0 : 1;
                int predicted = components(cell.getPathClass()).contains(marker) ? 0 : 1;
                counts[actual][predicted]++;
                indices.get(actual).get(predicted).add(i);
            }
            result.put(marker, new MultiClassConfusionMatrix(
                    List.of(positive(marker), negative(marker)), counts, indices, unlabeled, cells.size()));
        }
        return result;
    }

    /**
     * Finds the ground-truth class of each labeled cell: a point labels the cell it falls
     * inside (first point wins), then each unlocked, classified area labels the still-unlabeled
     * cells whose centroid lies inside it. Unclassified and ignored annotations label nothing.
     *
     * @param imageData the image
     * @param cells the cells to label
     * @param useAllDetections true if cells holds all detections
     * @return the class of each labeled cell
     */
    static Map<PathObject, PathClass> groundTruthClasses(
            ImageData<BufferedImage> imageData, List<PathObject> cells, boolean useAllDetections) {
        Map<PathObject, PathClass> truth = new LinkedHashMap<>();
        PathObjectHierarchy hierarchy = imageData.getHierarchy();
        List<PathObject> annotations = hierarchy.getAnnotationObjects().stream()
                .filter(a -> a.getROI() != null && a.getPathClass() != null && !isIgnored(a.getPathClass()))
                .toList();

        for (PathObject annotation : annotations) {
            if (!annotation.getROI().isPoint()) continue;
            for (var point : annotation.getROI().getAllPoints()) {
                for (PathObject obj : PathObjectTools.getObjectsForLocation(
                        hierarchy, point.getX(), point.getY(), 0, 0, -1)) {
                    boolean isMatch = useAllDetections ? obj.isDetection() : obj.isCell();
                    if (isMatch && !truth.containsKey(obj)) {
                        truth.put(obj, annotation.getPathClass());
                        break;
                    }
                }
            }
        }
        for (PathObject annotation : annotations) {
            if (annotation.getROI().isPoint() || annotation.isLocked()) continue;
            for (PathObject cell : cells) {
                if (truth.containsKey(cell)) continue;
                if (annotation.getROI().contains(cell.getROI().getCentroidX(), cell.getROI().getCentroidY())) {
                    truth.put(cell, annotation.getPathClass());
                }
            }
        }
        return truth;
    }

    private static boolean isIgnored(PathClass pathClass) {
        return PathClassTools.isIgnoredClass(pathClass)
                || pathClass.toString().startsWith(ClassDiscovery.IGNORE_PREFIX);
    }
}
