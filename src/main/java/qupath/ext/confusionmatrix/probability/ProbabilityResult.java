package qupath.ext.confusionmatrix.probability;

import qupath.lib.objects.PathObject;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Immutable container for per-object probability vectors extracted from a classifier.
 * <p>
 * Each PathObject maps to a double[] of length K (number of classes), where each
 * element is the predicted probability for the corresponding class in {@link #classNames()}.
 *
 * @author Michael Nelson
 */
public final class ProbabilityResult {

    private final Map<PathObject, double[]> probabilities;
    private final List<String> classNames;
    private final String classifierName;

    /**
     * Creates a new ProbabilityResult.
     *
     * @param probabilities map from PathObject to probability vector (length K)
     * @param classNames    ordered list of class names corresponding to probability indices
     * @param classifierName display name of the classifier that produced these probabilities
     */
    public ProbabilityResult(Map<PathObject, double[]> probabilities,
                             List<String> classNames,
                             String classifierName) {
        this.probabilities = Collections.unmodifiableMap(probabilities);
        this.classNames = List.copyOf(classNames);
        this.classifierName = classifierName;
    }

    /**
     * Returns the per-object probability map. Each value is a double[] of length
     * equal to {@link #classNames()}.size().
     */
    public Map<PathObject, double[]> probabilities() {
        return probabilities;
    }

    /**
     * Returns the ordered list of class names. Index i in this list corresponds
     * to index i in each probability vector.
     */
    public List<String> classNames() {
        return classNames;
    }

    /**
     * Returns the display name of the classifier.
     */
    public String classifierName() {
        return classifierName;
    }

    /**
     * Returns the number of objects with probability vectors.
     */
    public int size() {
        return probabilities.size();
    }

    /**
     * Returns the number of classes (K).
     */
    public int numClasses() {
        return classNames.size();
    }
}
