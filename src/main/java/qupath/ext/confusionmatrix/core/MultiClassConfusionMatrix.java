package qupath.ext.confusionmatrix.core;

import java.util.*;

/**
 * Represents an N x N confusion matrix for multi-class classification.
 * <p>
 * The matrix stores counts where:
 * <ul>
 *   <li>Rows represent actual (ground truth) classes</li>
 *   <li>Columns represent predicted classes</li>
 *   <li>Cell [i][j] contains the count of items with actual class i predicted as class j</li>
 * </ul>
 *
 * @author Michael Nelson
 * @author Kristin Gallik
 */
public class MultiClassConfusionMatrix {

    private final List<String> classNames;
    private final int[][] matrix;
    private final int totalLabeled;
    private final int totalUnlabeled;
    private final int totalCells;

    // Store cell indices for each matrix position [actual][predicted]
    private final List<List<List<Integer>>> cellIndices;

    /**
     * Creates a multi-class confusion matrix.
     *
     * @param classNames ordered list of class names
     * @param matrix N x N count matrix where matrix[actual][predicted] = count
     * @param cellIndices indices of cells for each matrix position
     * @param totalUnlabeled count of cells without ground truth
     * @param totalCells total number of cells analyzed
     */
    public MultiClassConfusionMatrix(List<String> classNames, int[][] matrix,
                                     List<List<List<Integer>>> cellIndices,
                                     int totalUnlabeled, int totalCells) {
        this.classNames = List.copyOf(classNames);
        this.matrix = deepCopyMatrix(matrix);
        this.cellIndices = deepCopyCellIndices(cellIndices);
        this.totalUnlabeled = totalUnlabeled;
        this.totalCells = totalCells;

        // Calculate total labeled
        int labeled = 0;
        for (int[] row : matrix) {
            for (int count : row) {
                labeled += count;
            }
        }
        this.totalLabeled = labeled;
    }

    private int[][] deepCopyMatrix(int[][] original) {
        int[][] copy = new int[original.length][];
        for (int i = 0; i < original.length; i++) {
            copy[i] = Arrays.copyOf(original[i], original[i].length);
        }
        return copy;
    }

    private List<List<List<Integer>>> deepCopyCellIndices(List<List<List<Integer>>> original) {
        List<List<List<Integer>>> copy = new ArrayList<>();
        for (List<List<Integer>> row : original) {
            List<List<Integer>> rowCopy = new ArrayList<>();
            for (List<Integer> cell : row) {
                rowCopy.add(new ArrayList<>(cell));
            }
            copy.add(rowCopy);
        }
        return copy;
    }

    // === Accessors ===

    /**
     * Returns the ordered list of class names.
     * @return class names in matrix order
     */
    public List<String> getClassNames() {
        return classNames;
    }

    /**
     * Returns the number of classes.
     * @return N for an N x N matrix
     */
    public int getClassCount() {
        return classNames.size();
    }

    /**
     * Gets the count for a specific matrix cell.
     *
     * @param actualIndex row index (actual class)
     * @param predictedIndex column index (predicted class)
     * @return count of cells with this actual/predicted combination
     */
    public int getCount(int actualIndex, int predictedIndex) {
        return matrix[actualIndex][predictedIndex];
    }

    /**
     * Gets the cell indices for a specific matrix position.
     *
     * @param actualIndex row index (actual class)
     * @param predictedIndex column index (predicted class)
     * @return list of cell indices for this matrix position
     */
    public List<Integer> getCellIndices(int actualIndex, int predictedIndex) {
        return Collections.unmodifiableList(cellIndices.get(actualIndex).get(predictedIndex));
    }

    /**
     * Gets the maximum value in the matrix (for color scaling).
     * @return maximum cell count
     */
    public int getMaxValue() {
        int max = 0;
        for (int[] row : matrix) {
            for (int count : row) {
                max = Math.max(max, count);
            }
        }
        return max;
    }

    /**
     * Gets the total count for an actual class (row sum).
     *
     * @param actualIndex the actual class index
     * @return sum of all predictions for this actual class
     */
    public int getActualTotal(int actualIndex) {
        int sum = 0;
        for (int j = 0; j < classNames.size(); j++) {
            sum += matrix[actualIndex][j];
        }
        return sum;
    }

    /**
     * Gets the total count for a predicted class (column sum).
     *
     * @param predictedIndex the predicted class index
     * @return sum of all actual classes predicted as this class
     */
    public int getPredictedTotal(int predictedIndex) {
        int sum = 0;
        for (int i = 0; i < classNames.size(); i++) {
            sum += matrix[i][predictedIndex];
        }
        return sum;
    }

    /**
     * Checks if a cell is on the diagonal (correct prediction).
     *
     * @param actualIndex row index
     * @param predictedIndex column index
     * @return true if on diagonal (actual == predicted)
     */
    public boolean isDiagonal(int actualIndex, int predictedIndex) {
        return actualIndex == predictedIndex;
    }

    public int getTotalLabeled() {
        return totalLabeled;
    }

    public int getTotalUnlabeled() {
        return totalUnlabeled;
    }

    public int getTotalCells() {
        return totalCells;
    }

    /**
     * Checks if there is any labeled data.
     * @return true if at least one cell has ground truth
     */
    public boolean hasLabeledData() {
        return totalLabeled > 0;
    }

    // === Per-class metrics ===

    /**
     * Calculates precision for a specific class.
     * Precision = TP / (TP + FP) = diagonal / column sum
     *
     * @param classIndex the class index
     * @return precision for this class, or 0 if undefined
     */
    public double getPrecision(int classIndex) {
        int tp = matrix[classIndex][classIndex];
        int predictedTotal = getPredictedTotal(classIndex);
        return predictedTotal > 0 ? (double) tp / predictedTotal : 0.0;
    }

    /**
     * Calculates recall for a specific class.
     * Recall = TP / (TP + FN) = diagonal / row sum
     *
     * @param classIndex the class index
     * @return recall for this class, or 0 if undefined
     */
    public double getRecall(int classIndex) {
        int tp = matrix[classIndex][classIndex];
        int actualTotal = getActualTotal(classIndex);
        return actualTotal > 0 ? (double) tp / actualTotal : 0.0;
    }

    /**
     * Calculates F1 score for a specific class.
     *
     * @param classIndex the class index
     * @return F1 score for this class
     */
    public double getF1Score(int classIndex) {
        double precision = getPrecision(classIndex);
        double recall = getRecall(classIndex);
        return (precision + recall) > 0
                ? 2.0 * (precision * recall) / (precision + recall)
                : 0.0;
    }

    /**
     * Calculates specificity for a specific class.
     * Specificity = TN / (TN + FP)
     * <p>
     * For multi-class: TN = all samples not in this class that were correctly
     * predicted as not this class. FP = samples predicted as this class but
     * actually belonging to another class.
     *
     * @param classIndex the class index
     * @return specificity for this class, or 0 if undefined
     */
    public double getSpecificity(int classIndex) {
        // FP = column sum minus diagonal (predicted as this class but actually other)
        int fp = getPredictedTotal(classIndex) - matrix[classIndex][classIndex];

        // TN = total minus (row sum + column sum - diagonal)
        // = all samples that are neither actual nor predicted as this class
        int tn = totalLabeled - getActualTotal(classIndex) - getPredictedTotal(classIndex) + matrix[classIndex][classIndex];

        return (tn + fp) > 0 ? (double) tn / (tn + fp) : 0.0;
    }

    // === Overall metrics ===

    /**
     * Calculates overall accuracy.
     * Accuracy = sum of diagonal / total
     *
     * @return overall accuracy
     */
    public double getOverallAccuracy() {
        if (totalLabeled == 0) return 0.0;

        int correct = 0;
        for (int i = 0; i < classNames.size(); i++) {
            correct += matrix[i][i];
        }
        return (double) correct / totalLabeled;
    }

    /**
     * Calculates macro-averaged precision (unweighted average across classes).
     * @return macro precision
     */
    public double getMacroPrecision() {
        if (classNames.isEmpty()) return 0.0;

        double sum = 0.0;
        for (int i = 0; i < classNames.size(); i++) {
            sum += getPrecision(i);
        }
        return sum / classNames.size();
    }

    /**
     * Calculates macro-averaged recall (unweighted average across classes).
     * @return macro recall
     */
    public double getMacroRecall() {
        if (classNames.isEmpty()) return 0.0;

        double sum = 0.0;
        for (int i = 0; i < classNames.size(); i++) {
            sum += getRecall(i);
        }
        return sum / classNames.size();
    }

    /**
     * Calculates macro-averaged F1 score.
     * @return macro F1
     */
    public double getMacroF1() {
        if (classNames.isEmpty()) return 0.0;

        double sum = 0.0;
        for (int i = 0; i < classNames.size(); i++) {
            sum += getF1Score(i);
        }
        return sum / classNames.size();
    }

    /**
     * Calculates macro-averaged specificity (unweighted average across classes).
     * @return macro specificity
     */
    public double getMacroSpecificity() {
        if (classNames.isEmpty()) return 0.0;

        double sum = 0.0;
        for (int i = 0; i < classNames.size(); i++) {
            sum += getSpecificity(i);
        }
        return sum / classNames.size();
    }

    /**
     * Gets coverage percentage.
     * @return percentage of cells with ground truth labels
     */
    public double getCoverage() {
        return totalCells > 0 ? (double) totalLabeled / totalCells * 100.0 : 0.0;
    }

    // === Additional metrics recommended by Metrics Reloaded ===

    /**
     * Calculates Balanced Accuracy (average of per-class recalls).
     * This is equivalent to Macro Recall but named explicitly as recommended
     * by Metrics Reloaded for prevalence-independent evaluation.
     * <p>
     * Balanced Accuracy is robust to class imbalance, unlike Overall Accuracy.
     *
     * @return balanced accuracy (average of per-class sensitivities/recalls)
     */
    public double getBalancedAccuracy() {
        return getMacroRecall(); // Balanced Accuracy = average of per-class recalls
    }

    /**
     * Calculates micro-averaged precision (weighted by class prevalence).
     * Micro Precision = Total TP / Total Predicted Positives
     * <p>
     * In multi-class, this equals Overall Accuracy since each sample
     * contributes one prediction.
     *
     * @return micro precision
     */
    public double getMicroPrecision() {
        if (totalLabeled == 0) return 0.0;
        int totalTP = 0;
        for (int i = 0; i < classNames.size(); i++) {
            totalTP += matrix[i][i];
        }
        return (double) totalTP / totalLabeled;
    }

    /**
     * Calculates micro-averaged recall (weighted by class prevalence).
     * Micro Recall = Total TP / Total Actual Positives
     * <p>
     * In multi-class, this equals Overall Accuracy since each sample
     * has exactly one actual class.
     *
     * @return micro recall
     */
    public double getMicroRecall() {
        return getMicroPrecision(); // In multi-class, micro precision = micro recall = accuracy
    }

    /**
     * Calculates micro-averaged F1 score.
     * In multi-class classification, Micro F1 = Micro Precision = Micro Recall = Accuracy.
     *
     * @return micro F1
     */
    public double getMicroF1() {
        return getMicroPrecision();
    }

    /**
     * Calculates Cohen's Kappa coefficient.
     * Kappa measures agreement corrected for chance agreement.
     * <p>
     * Kappa = (observed accuracy - expected accuracy) / (1 - expected accuracy)
     * <p>
     * Interpretation:
     * <ul>
     *   <li>< 0: Less than chance agreement</li>
     *   <li>0.01-0.20: Slight agreement</li>
     *   <li>0.21-0.40: Fair agreement</li>
     *   <li>0.41-0.60: Moderate agreement</li>
     *   <li>0.61-0.80: Substantial agreement</li>
     *   <li>0.81-1.00: Almost perfect agreement</li>
     * </ul>
     *
     * @return Cohen's Kappa coefficient
     */
    public double getCohensKappa() {
        if (totalLabeled == 0) return 0.0;

        // Observed accuracy (proportion of agreement)
        double po = getOverallAccuracy();

        // Expected accuracy (chance agreement)
        // pe = sum over classes of (row_total * col_total) / total^2
        double pe = 0.0;
        for (int i = 0; i < classNames.size(); i++) {
            double rowTotal = getActualTotal(i);
            double colTotal = getPredictedTotal(i);
            pe += (rowTotal * colTotal) / ((double) totalLabeled * totalLabeled);
        }

        // Kappa = (po - pe) / (1 - pe)
        if (pe >= 1.0) return 1.0; // Perfect agreement by chance (edge case)
        return (po - pe) / (1.0 - pe);
    }

    /**
     * Calculates the Matthews Correlation Coefficient (MCC) for multi-class classification.
     * MCC is considered one of the most robust single metrics for classification.
     * <p>
     * Uses the multi-class generalization:
     * MCC = (c * s - sum(pk * tk)) / sqrt((s^2 - sum(pk^2)) * (s^2 - sum(tk^2)))
     * where:
     * <ul>
     *   <li>c = total correct (sum of diagonal)</li>
     *   <li>s = total samples</li>
     *   <li>pk = samples predicted as class k</li>
     *   <li>tk = samples truly in class k</li>
     * </ul>
     * <p>
     * MCC ranges from -1 to +1:
     * <ul>
     *   <li>+1: Perfect prediction</li>
     *   <li>0: No better than random</li>
     *   <li>-1: Total disagreement</li>
     * </ul>
     *
     * @return Matthews Correlation Coefficient
     */
    public double getMatthewsCorrelationCoefficient() {
        if (totalLabeled == 0) return 0.0;

        int n = classNames.size();
        double s = totalLabeled;

        // c = sum of diagonal (correct predictions)
        double c = 0;
        for (int i = 0; i < n; i++) {
            c += matrix[i][i];
        }

        // Calculate sums needed for MCC
        double sumPkTk = 0; // sum of pk * tk
        double sumPk2 = 0;  // sum of pk^2
        double sumTk2 = 0;  // sum of tk^2

        for (int k = 0; k < n; k++) {
            double pk = getPredictedTotal(k); // predicted as class k
            double tk = getActualTotal(k);    // truly class k
            sumPkTk += pk * tk;
            sumPk2 += pk * pk;
            sumTk2 += tk * tk;
        }

        // MCC = (c * s - sumPkTk) / sqrt((s^2 - sumPk2) * (s^2 - sumTk2))
        double numerator = c * s - sumPkTk;
        double denominator = Math.sqrt((s * s - sumPk2) * (s * s - sumTk2));

        if (denominator == 0) return 0.0;
        return numerator / denominator;
    }

    // === Class imbalance detection ===

    /**
     * Gets the imbalance ratio (largest class / smallest class).
     * A ratio > 2 suggests significant class imbalance.
     *
     * @return ratio of largest to smallest class, or 1.0 if single class
     */
    public double getClassImbalanceRatio() {
        if (classNames.isEmpty()) return 1.0;

        int minCount = Integer.MAX_VALUE;
        int maxCount = 0;

        for (int i = 0; i < classNames.size(); i++) {
            int count = getActualTotal(i);
            if (count > 0) {
                minCount = Math.min(minCount, count);
                maxCount = Math.max(maxCount, count);
            }
        }

        if (minCount == 0 || minCount == Integer.MAX_VALUE) return 1.0;
        return (double) maxCount / minCount;
    }

    /**
     * Checks if the dataset has significant class imbalance.
     * Returns true if the largest class has more than 2x the samples of the smallest.
     *
     * @return true if class imbalance ratio > 2
     */
    public boolean hasClassImbalance() {
        return getClassImbalanceRatio() > 2.0;
    }

    /**
     * Gets the minimum sample count across all classes.
     *
     * @return minimum class sample count
     */
    public int getMinClassCount() {
        int minCount = Integer.MAX_VALUE;
        for (int i = 0; i < classNames.size(); i++) {
            int count = getActualTotal(i);
            if (count > 0) {
                minCount = Math.min(minCount, count);
            }
        }
        return minCount == Integer.MAX_VALUE ? 0 : minCount;
    }

    /**
     * Gets the maximum sample count across all classes.
     *
     * @return maximum class sample count
     */
    public int getMaxClassCount() {
        int maxCount = 0;
        for (int i = 0; i < classNames.size(); i++) {
            maxCount = Math.max(maxCount, getActualTotal(i));
        }
        return maxCount;
    }

    /**
     * Checks if any class has fewer than the specified minimum samples.
     * A common threshold is 30 samples for reliable metrics.
     *
     * @param minSamples minimum acceptable sample count
     * @return true if any class has fewer than minSamples
     */
    public boolean hasSmallSampleClass(int minSamples) {
        for (int i = 0; i < classNames.size(); i++) {
            if (getActualTotal(i) < minSamples && getActualTotal(i) > 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Gets list of classes with sample counts below threshold.
     *
     * @param minSamples minimum acceptable sample count
     * @return list of class names with insufficient samples
     */
    public List<String> getSmallSampleClasses(int minSamples) {
        List<String> smallClasses = new ArrayList<>();
        for (int i = 0; i < classNames.size(); i++) {
            int count = getActualTotal(i);
            if (count > 0 && count < minSamples) {
                smallClasses.add(classNames.get(i) + " (n=" + count + ")");
            }
        }
        return smallClasses;
    }

    /**
     * Gets the support (sample count) for each class.
     *
     * @return map of class name to sample count
     */
    public Map<String, Integer> getClassSupport() {
        Map<String, Integer> support = new LinkedHashMap<>();
        for (int i = 0; i < classNames.size(); i++) {
            support.put(classNames.get(i), getActualTotal(i));
        }
        return support;
    }

    /**
     * Creates a matrix from pre-computed counts only (no cell index tracking).
     * Used internally by bootstrap resampling where only metrics are needed.
     *
     * @param classNames ordered list of class names
     * @param counts N x N count matrix
     * @param totalUnlabeled count of cells without ground truth
     * @param totalCells total number of cells analyzed
     * @return a new confusion matrix without cell index tracking
     */
    public static MultiClassConfusionMatrix fromCounts(
            List<String> classNames, int[][] counts, int totalUnlabeled, int totalCells) {
        int n = classNames.size();
        List<List<List<Integer>>> emptyCellIndices = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            List<List<Integer>> row = new ArrayList<>();
            for (int j = 0; j < n; j++) {
                row.add(Collections.emptyList());
            }
            emptyCellIndices.add(row);
        }
        return new MultiClassConfusionMatrix(classNames, counts, emptyCellIndices, totalUnlabeled, totalCells);
    }

    @Override
    public String toString() {
        return String.format("MultiClassConfusionMatrix[classes=%d, labeled=%d, unlabeled=%d, accuracy=%.3f]",
                classNames.size(), totalLabeled, totalUnlabeled, getOverallAccuracy());
    }
}
