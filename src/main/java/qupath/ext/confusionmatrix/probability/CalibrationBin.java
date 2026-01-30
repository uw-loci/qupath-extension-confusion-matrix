package qupath.ext.confusionmatrix.probability;

/**
 * Represents a single calibration bin for probability calibration analysis.
 * <p>
 * Each bin covers a range of predicted probabilities and tracks the average
 * predicted probability, the actual fraction of positive cases, and the
 * number of samples in the bin.
 *
 * @param lowerBound    lower bound of the probability bin (inclusive)
 * @param upperBound    upper bound of the probability bin (exclusive, except for last bin)
 * @param avgPredicted  average predicted probability within this bin
 * @param actualFraction fraction of samples in this bin that actually belong to the class
 * @param count         number of samples falling in this bin
 *
 * @author Michael Nelson
 */
public record CalibrationBin(
        double lowerBound,
        double upperBound,
        double avgPredicted,
        double actualFraction,
        int count
) {

    /**
     * Returns the midpoint of this bin's range.
     */
    public double midpoint() {
        return (lowerBound + upperBound) / 2.0;
    }

    /**
     * Returns the calibration error for this bin (|predicted - actual|).
     */
    public double calibrationError() {
        return Math.abs(avgPredicted - actualFraction);
    }

    @Override
    public String toString() {
        return String.format("CalibrationBin[%.2f-%.2f: predicted=%.3f, actual=%.3f, n=%d]",
                lowerBound, upperBound, avgPredicted, actualFraction, count);
    }
}
