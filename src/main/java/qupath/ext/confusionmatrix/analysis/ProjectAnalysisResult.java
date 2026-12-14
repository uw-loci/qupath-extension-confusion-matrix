package qupath.ext.confusionmatrix.analysis;

import qupath.ext.confusionmatrix.core.MultiClassConfusionMatrix;

import java.util.*;

/**
 * Holds aggregated confusion matrix analysis results across multiple images.
 * <p>
 * Provides both the aggregated matrix (summing all cells across images) and
 * access to individual image results. Supports breakdown by image for any
 * matrix cell position.
 *
 * @author Michael Nelson
 * @author Kristin Gallik
 */
public class ProjectAnalysisResult {

    private final List<ImageAnalysisResult> imageResults;
    private final List<String> allClasses;
    private final MultiClassConfusionMatrix aggregatedMatrix;
    private final long analysisTimeMs;

    // Per-cell breakdown: [actual][predicted] -> map of imageIndex -> count
    private final List<List<Map<Integer, Integer>>> cellBreakdown;

    /**
     * Creates a project result from an already aggregated matrix.
     *
     * @param imageResults list of per-image analysis results
     * @param allClasses ordered class list of the aggregated matrix
     * @param aggregatedMatrix the pooled matrix
     * @param cellBreakdown per matrix cell, image index to cell count
     * @param analysisTimeMs total analysis time in milliseconds
     */
    private ProjectAnalysisResult(List<ImageAnalysisResult> imageResults,
                                  List<String> allClasses,
                                  MultiClassConfusionMatrix aggregatedMatrix,
                                  List<List<Map<Integer, Integer>>> cellBreakdown,
                                  long analysisTimeMs) {
        this.imageResults = Collections.unmodifiableList(new ArrayList<>(imageResults));
        this.allClasses = Collections.unmodifiableList(new ArrayList<>(allClasses));
        this.aggregatedMatrix = aggregatedMatrix;
        this.cellBreakdown = cellBreakdown;
        this.analysisTimeMs = analysisTimeMs;
    }

    /**
     * Aggregates multiple image results into a single project result.
     *
     * @param imageResults list of per-image analysis results
     * @param allClasses ordered list of selected classes; prediction-only classes found in
     *                   any image (such as None) are appended
     * @param analysisTimeMs total analysis time in milliseconds
     * @return the aggregated project result
     */
    public static ProjectAnalysisResult aggregate(
            List<ImageAnalysisResult> imageResults,
            List<String> allClasses,
            long analysisTimeMs) {

        // Prediction-only classes from any image (such as None for unclassified cells)
        // are appended, so their cells still count as errors in the pooled matrix.
        Set<String> extraClasses = new TreeSet<>();
        for (ImageAnalysisResult imgResult : imageResults) {
            MultiClassConfusionMatrix imgMatrix = imgResult.getMatrix();
            if (imgMatrix != null) {
                for (String name : imgMatrix.getClassNames()) {
                    if (!allClasses.contains(name)) {
                        extraClasses.add(name);
                    }
                }
            }
        }
        List<String> classes = new ArrayList<>(allClasses);
        classes.addAll(extraClasses);
        allClasses = classes;
        int n = allClasses.size();

        Map<String, Integer> classIndex = new HashMap<>();
        for (int i = 0; i < n; i++) {
            classIndex.put(allClasses.get(i), i);
        }

        // Initialize aggregated matrix and breakdown tracking
        int[][] matrix = new int[n][n];
        List<List<Map<Integer, Integer>>> breakdown = new ArrayList<>();
        List<List<List<Integer>>> cellIndices = new ArrayList<>();

        for (int i = 0; i < n; i++) {
            List<Map<Integer, Integer>> row = new ArrayList<>();
            List<List<Integer>> indicesRow = new ArrayList<>();
            for (int j = 0; j < n; j++) {
                row.add(new HashMap<>());
                indicesRow.add(new ArrayList<>()); // Empty - we track breakdown differently
            }
            breakdown.add(row);
            cellIndices.add(indicesRow);
        }

        int totalUnlabeled = 0;
        int totalCells = 0;

        // Aggregate each image's matrix
        for (int imgIdx = 0; imgIdx < imageResults.size(); imgIdx++) {
            ImageAnalysisResult imgResult = imageResults.get(imgIdx);
            MultiClassConfusionMatrix imgMatrix = imgResult.getMatrix();

            if (imgMatrix == null || !imgMatrix.hasLabeledData()) {
                continue;
            }

            totalCells += imgMatrix.getTotalCells();
            totalUnlabeled += imgMatrix.getTotalUnlabeled();

            List<String> imgClasses = imgMatrix.getClassNames();

            // Map this image's matrix to the unified class list
            for (int i = 0; i < imgClasses.size(); i++) {
                Integer newI = classIndex.get(imgClasses.get(i));
                if (newI == null) continue; // Not expected: allClasses includes every image's classes

                for (int j = 0; j < imgClasses.size(); j++) {
                    Integer newJ = classIndex.get(imgClasses.get(j));
                    if (newJ == null) continue;

                    int count = imgMatrix.getCount(i, j);
                    if (count > 0) {
                        matrix[newI][newJ] += count;
                        // Track breakdown: which image contributed how many cells
                        breakdown.get(newI).get(newJ).merge(imgIdx, count, Integer::sum);
                    }
                }
            }
        }

        // Create the aggregated matrix
        MultiClassConfusionMatrix aggregated = new MultiClassConfusionMatrix(
                allClasses, matrix, cellIndices, totalUnlabeled, totalCells);

        return new ProjectAnalysisResult(imageResults, allClasses, aggregated, breakdown, analysisTimeMs);
    }

    /**
     * Returns the list of per-image results.
     * @return unmodifiable list of image results
     */
    public List<ImageAnalysisResult> getImageResults() {
        return imageResults;
    }

    /**
     * Returns the list of all classes in the analysis.
     * @return unmodifiable list of class names
     */
    public List<String> getAllClasses() {
        return allClasses;
    }

    /**
     * Returns each image's counts on the pooled class list, for images with labeled data,
     * in image order. Rows are ground truth, columns prediction.
     *
     * @return one count matrix per image with labeled data
     */
    public List<int[][]> getPerImageCounts() {
        int n = allClasses.size();
        List<int[][]> out = new ArrayList<>();
        for (int img = 0; img < imageResults.size(); img++) {
            MultiClassConfusionMatrix m = imageResults.get(img).getMatrix();
            if (m == null || !m.hasLabeledData()) {
                continue;
            }
            int[][] counts = new int[n][n];
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    counts[i][j] = cellBreakdown.get(i).get(j).getOrDefault(img, 0);
                }
            }
            out.add(counts);
        }
        return out;
    }

    /**
     * Returns the aggregated confusion matrix.
     * @return the aggregated matrix
     */
    public MultiClassConfusionMatrix getAggregatedMatrix() {
        return aggregatedMatrix;
    }

    /**
     * Returns the total analysis time.
     * @return analysis time in milliseconds
     */
    public long getAnalysisTimeMs() {
        return analysisTimeMs;
    }

    /**
     * Gets the number of images with valid data.
     * @return count of images with valid analysis results
     */
    public int getValidImageCount() {
        return (int) imageResults.stream()
                .filter(ImageAnalysisResult::hasValidData)
                .count();
    }

    /**
     * Gets the total number of labeled cells across all images.
     * @return total labeled cell count
     */
    public int getTotalLabeledCells() {
        return aggregatedMatrix != null ? aggregatedMatrix.getTotalLabeled() : 0;
    }

    /**
     * Gets the breakdown of a matrix cell by image.
     * <p>
     * Returns a map where keys are image indices and values are the count
     * of cells from that image in this matrix position.
     *
     * @param actualIndex row index (actual class)
     * @param predictedIndex column index (predicted class)
     * @return map of image index to cell count
     */
    public Map<Integer, Integer> getCellBreakdown(int actualIndex, int predictedIndex) {
        if (actualIndex < 0 || actualIndex >= cellBreakdown.size() ||
            predictedIndex < 0 || predictedIndex >= cellBreakdown.get(actualIndex).size()) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(cellBreakdown.get(actualIndex).get(predictedIndex));
    }

    /**
     * Gets a formatted breakdown string for a matrix cell.
     *
     * @param actualIndex row index
     * @param predictedIndex column index
     * @return formatted string showing per-image counts
     */
    public String getCellBreakdownText(int actualIndex, int predictedIndex) {
        Map<Integer, Integer> breakdown = getCellBreakdown(actualIndex, predictedIndex);
        if (breakdown.isEmpty()) {
            return "No cells";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Per-image breakdown:\n");

        List<Map.Entry<Integer, Integer>> sorted = new ArrayList<>(breakdown.entrySet());
        sorted.sort((a, b) -> b.getValue().compareTo(a.getValue())); // Sort by count descending

        for (Map.Entry<Integer, Integer> entry : sorted) {
            int imgIdx = entry.getKey();
            int count = entry.getValue();
            String imgName = imageResults.get(imgIdx).getImageName();
            // Truncate long names
            if (imgName.length() > 30) {
                imgName = imgName.substring(0, 27) + "...";
            }
            sb.append(String.format("  %s: %d\n", imgName, count));
        }

        return sb.toString();
    }

    /**
     * Gets the number of images flagged as outliers.
     * @return outlier count
     */
    public int getOutlierCount() {
        return (int) imageResults.stream()
                .filter(ImageAnalysisResult::isOutlier)
                .count();
    }

    /**
     * Checks if the analysis has any valid data.
     * @return true if at least one image has valid data
     */
    public boolean hasValidData() {
        return aggregatedMatrix != null && aggregatedMatrix.hasLabeledData();
    }

    @Override
    public String toString() {
        return String.format("ProjectAnalysisResult[images=%d, classes=%d, cells=%d, outliers=%d]",
                imageResults.size(), allClasses.size(), getTotalLabeledCells(), getOutlierCount());
    }
}
