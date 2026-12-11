package qupath.ext.confusionmatrix.probability;

import org.bytedeco.opencv.opencv_core.Mat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.lib.classifiers.object.ObjectClassifier;
import qupath.lib.classifiers.object.ObjectClassifiers;
import qupath.lib.images.ImageData;
import qupath.lib.objects.PathObject;
import qupath.lib.objects.classes.PathClass;
import qupath.opencv.ml.OpenCVClassifiers;
import qupath.opencv.ml.objects.features.FeatureExtractor;

import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.FloatBuffer;
import java.nio.file.Path;
import java.util.*;

/**
 * Extracts per-class probability vectors from a QuPath object classifier.
 * <p>
 * Reads the feature extractor and the internal {@code OpenCVStatModel} of an
 * OpenCVMLClassifier by reflection, then calls QuPath's
 * {@code OpenCVStatModel.predict(samples, results, probabilities)}. In QuPath this gives
 * probabilities for RTrees (vote fractions), ANN_MLP and NormalBayes; other model types
 * are refused. Values are clamped to [0, 1] and normalized to sum to 1.
 * <p>
 * Before that, measurements named "Classifier: &lt;class&gt;" on the objects (for example
 * written by a user script; QuPath does not write them) are used if present.
 * <p>
 * Every failure returned to the caller is logged: WARN for an unsupported or missing input,
 * ERROR for an unexpected failure.
 *
 * @author Michael Nelson
 */
public final class ProbabilityExtractor {

    private static final Logger logger = LoggerFactory.getLogger(ProbabilityExtractor.class);

    private static final String OPENCV_ML_CLASSIFIER_CLASS = "qupath.opencv.ml.objects.OpenCVMLClassifier";
    private static final String DNN_CLASSIFIER_CLASS = "qupath.ext.djl.DjlObjectClassifier";

    private ProbabilityExtractor() {
        // Static utility class
    }

    /**
     * Result type for extraction attempts that may fail with a user-facing message.
     */
    public sealed interface ExtractionResult {
        record Success(ProbabilityResult result) implements ExtractionResult {}
        record Failure(String message) implements ExtractionResult {}
    }

    /**
     * Extracts per-class probabilities for the cells (or all detections) in the image.
     *
     * @param classifierPath path to the classifier JSON file
     * @param imageData      the image data to extract features from
     * @param useAllDetections if true, process all detections; if false, only cells
     * @return ExtractionResult containing either the probabilities or an error message
     */
    public static ExtractionResult extract(Path classifierPath,
                                            ImageData<BufferedImage> imageData,
                                            boolean useAllDetections) {
        if (classifierPath == null) {
            return warnFailure("No classifier path specified.");
        }
        if (imageData == null) {
            return warnFailure("No image data available.");
        }

        // Load the classifier
        ObjectClassifier<BufferedImage> classifier;
        try {
            classifier = ObjectClassifiers.readClassifier(classifierPath);
        } catch (Exception e) {
            logger.error("Failed to load classifier from {}", classifierPath, e);
            return new ExtractionResult.Failure(
                    "Failed to load classifier: " + e.getMessage());
        }

        if (classifier == null) {
            return errorFailure("Classifier file could not be read.");
        }

        String classifierClassName = classifier.getClass().getName();
        String classifierName = classifierPath.getFileName().toString();

        // Check for DNN classifiers
        if (classifierClassName.contains("Djl") || classifierClassName.contains("DNN")
                || classifierClassName.contains("Dnn")) {
            return warnFailure(
                    "Probability metrics are available for OpenCV object classifiers only.\n" +
                    "This classifier type is not supported: " + classifierClassName);
        }

        // Check for OpenCVMLClassifier
        if (!classifierClassName.equals(OPENCV_ML_CLASSIFIER_CLASS)) {
            return warnFailure(
                    "Only OpenCV ML classifiers are supported for probability extraction.\n" +
                    "Detected classifier type: " + classifierClassName);
        }

        // Get objects to process
        List<PathObject> objects = new ArrayList<>(useAllDetections
                ? imageData.getHierarchy().getDetectionObjects()
                : imageData.getHierarchy().getCellObjects());

        if (objects.isEmpty()) {
            String objectType = useAllDetections ? "detections" : "cells";
            return warnFailure("No " + objectType + " found in the image.");
        }

        // First, check if probability measurements already exist on objects
        ProbabilityResult existingProbs = tryReadExistingProbabilities(objects, classifier);
        if (existingProbs != null) {
            logger.info("Read existing probability measurements for {} objects", existingProbs.size());
            return new ExtractionResult.Success(existingProbs);
        }

        // Use reflection to extract probabilities from the OpenCVMLClassifier
        return extractViaReflection(classifier, imageData, objects, classifierName);
    }

    /**
     * Reads per-class scores from measurements named "Classifier: &lt;class&gt;" (for example
     * written by a user script; QuPath itself does not write them). Objects missing any of
     * these measurements are left out.
     *
     * @param objects the objects to read
     * @param classifier the classifier whose class list names the measurements
     * @return the scores, or null if the first object lacks the first class's measurement
     *         or no object has all of them
     */
    private static ProbabilityResult tryReadExistingProbabilities(
            List<PathObject> objects, ObjectClassifier<BufferedImage> classifier) {

        // Get the class names from the classifier's path classes
        List<PathClass> pathClasses = getPathClassesFromClassifier(classifier);
        if (pathClasses == null || pathClasses.isEmpty()) {
            return null;
        }

        List<String> classNames = pathClasses.stream()
                .map(PathClass::toString)
                .toList();

        // Check the first object for probability measurements
        PathObject firstObject = objects.get(0);
        String testKey = "Classifier: " + classNames.get(0);
        if (!firstObject.getMeasurements().containsKey(testKey)) {
            return null;
        }

        // Read probabilities from measurements
        Map<PathObject, double[]> probMap = new LinkedHashMap<>();
        int k = classNames.size();

        for (PathObject obj : objects) {
            double[] probs = new double[k];
            boolean hasAll = true;
            for (int i = 0; i < k; i++) {
                String key = "Classifier: " + classNames.get(i);
                Number val = obj.getMeasurements().get(key);
                if (val == null) {
                    hasAll = false;
                    break;
                }
                probs[i] = val.doubleValue();
            }
            if (hasAll) {
                probMap.put(obj, probs);
            }
        }

        if (probMap.isEmpty()) {
            return null;
        }

        return new ProbabilityResult(probMap, classNames, "existing measurements");
    }

    /**
     * Extracts probabilities via reflection into OpenCVMLClassifier internals.
     */
    private static ExtractionResult extractViaReflection(
            ObjectClassifier<BufferedImage> classifier,
            ImageData<BufferedImage> imageData,
            List<PathObject> objects,
            String classifierName) {

        try {
            // Reflect into the classifier to get internal components
            Class<?> classifierClass = classifier.getClass();

            // 1. Get pathClasses field -> List<PathClass>
            Field pathClassesField = findField(classifierClass, "pathClasses");
            if (pathClassesField == null) {
                return errorFailure(
                        "Could not access classifier internals (QuPath version change?).\n" +
                        "Field 'pathClasses' not found in " + classifierClass.getName());
            }
            pathClassesField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<PathClass> pathClasses = (List<PathClass>) pathClassesField.get(classifier);
            List<String> classNames = pathClasses.stream()
                    .map(PathClass::toString)
                    .toList();

            // 2. Get featureExtractor field
            Field featureExtractorField = findField(classifierClass, "featureExtractor");
            if (featureExtractorField == null) {
                return errorFailure(
                        "Could not access classifier internals (QuPath version change?).\n" +
                        "Field 'featureExtractor' not found.");
            }
            featureExtractorField.setAccessible(true);
            @SuppressWarnings("unchecked")
            FeatureExtractor<BufferedImage> featureExtractor =
                    (FeatureExtractor<BufferedImage>) featureExtractorField.get(classifier);

            // 3. Get the OpenCVStatModel wrapper
            Field cvClassifierField = findField(classifierClass, "classifier");
            if (cvClassifierField == null) {
                return errorFailure(
                        "Could not access classifier internals (QuPath version change?).\n" +
                        "Field 'classifier' not found.");
            }
            cvClassifierField.setAccessible(true);
            Object cvClassifier = cvClassifierField.get(classifier);

            // 4. Extract features for all objects
            int nFeatures = featureExtractor.nFeatures();
            int nObjects = objects.size();
            int k = classNames.size();

            logger.info("Extracting features for {} objects ({} features, {} classes)",
                    nObjects, nFeatures, k);

            // 5. Create OpenCV Mat for samples, extract features directly into it, and predict
            Map<PathObject, double[]> probMap = new LinkedHashMap<>();

            try (Mat samples = new Mat(nObjects, nFeatures, org.bytedeco.opencv.global.opencv_core.CV_32F)) {
                FloatBuffer featureBuffer = samples.createBuffer();
                featureExtractor.extractFeatures(imageData, objects, featureBuffer);
                double[][] probs = predictProbabilities(cvClassifier, samples, k);
                if (probs == null) {
                    return warnFailure(
                            "This classifier type does not report class probabilities.");
                }
                for (int i = 0; i < nObjects; i++) {
                    probMap.put(objects.get(i), probs[i]);
                }
            }

            if (probMap.isEmpty()) {
                return errorFailure(
                        "Probability extraction produced no results.\n" +
                        "The classifier may not support probability output.");
            }

            // Clamp probabilities to [0, 1] and normalize
            for (var entry : probMap.entrySet()) {
                double[] probs = entry.getValue();
                clampAndNormalize(probs);
            }

            logger.info("Successfully extracted probabilities for {} objects across {} classes",
                    probMap.size(), k);

            return new ExtractionResult.Success(
                    new ProbabilityResult(probMap, classNames, classifierName));

        } catch (SecurityException e) {
            logger.error("Security policy prevents reflective access", e);
            return new ExtractionResult.Failure(
                    "Java security policy prevents access to classifier internals.\n" +
                    "Reflective access to classifier fields is blocked.");
        } catch (Exception e) {
            logger.error("Failed to extract probabilities via reflection", e);
            return new ExtractionResult.Failure(
                    "Probability extraction failed: " + e.getMessage());
        }
    }

    /**
     * Predicts per-class probabilities for every row of a sample matrix.
     *
     * @param cvClassifier the classifier's internal OpenCV model wrapper
     * @param samples one row of features per object
     * @param numClasses number of classes
     * @return one probability vector per row, or null if the model gives none
     */
    static double[][] predictProbabilities(Object cvClassifier, Mat samples, int numClasses) {
        if (!(cvClassifier instanceof OpenCVClassifiers.OpenCVStatModel model) || !model.supportsProbabilities()) {
            return null;
        }
        int n = samples.rows();
        double[][] out = new double[n][numClasses];
        try (Mat results = new Mat(); Mat probabilities = new Mat()) {
            model.predict(samples, results, probabilities);
            if (probabilities.rows() != n || probabilities.cols() != numClasses) {
                logger.warn("Classifier returned a {} x {} probability matrix for {} objects and {} classes",
                        probabilities.rows(), probabilities.cols(), n, numClasses);
                return null;
            }
            var indexer = probabilities.createIndexer();
            for (int i = 0; i < n; i++) {
                for (int c = 0; c < numClasses; c++) {
                    out[i][c] = indexer.getDouble(new long[] {i, c});
                }
            }
            indexer.close();
        }
        return out;
    }

    /**
     * Logs a failure caused by missing or unsupported input at WARN and wraps it.
     *
     * @param message the message shown to the user
     * @return the failure
     */
    private static ExtractionResult.Failure warnFailure(String message) {
        logger.warn("Probability extraction: {}", message);
        return new ExtractionResult.Failure(message);
    }

    /**
     * Logs an unexpected failure at ERROR and wraps it.
     *
     * @param message the message shown to the user
     * @return the failure
     */
    private static ExtractionResult.Failure errorFailure(String message) {
        logger.error("Probability extraction failed: {}", message);
        return new ExtractionResult.Failure(message);
    }

    /**
     * Gets PathClass list from classifier using reflection.
     */
    @SuppressWarnings("unchecked")
    private static List<PathClass> getPathClassesFromClassifier(
            ObjectClassifier<BufferedImage> classifier) {
        try {
            // Try getPathClasses() method first (public API)
            var method = classifier.getClass().getMethod("getPathClasses");
            return (List<PathClass>) method.invoke(classifier);
        } catch (NoSuchMethodException ignored) {
            // Fall through to reflection
        } catch (Exception e) {
            logger.debug("getPathClasses() failed: {}", e.getMessage());
        }

        // Reflect into pathClasses field
        try {
            Field field = findField(classifier.getClass(), "pathClasses");
            if (field != null) {
                field.setAccessible(true);
                return (List<PathClass>) field.get(classifier);
            }
        } catch (Exception e) {
            logger.debug("pathClasses field access failed: {}", e.getMessage());
        }

        return null;
    }

    /**
     * Finds a declared field by name, searching up the class hierarchy.
     */
    private static Field findField(Class<?> clazz, String fieldName) {
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            try {
                return current.getDeclaredField(fieldName);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    /**
     * Clamps values to [0, 1] and normalizes so they sum to 1.
     */
    private static void clampAndNormalize(double[] probs) {
        double sum = 0;
        boolean needsClamp = false;
        for (int i = 0; i < probs.length; i++) {
            if (probs[i] < 0 || probs[i] > 1) {
                needsClamp = true;
            }
            probs[i] = Math.max(0, Math.min(1, probs[i]));
            sum += probs[i];
        }

        if (needsClamp) {
            logger.debug("Clamped probability values outside [0, 1]");
        }

        // Normalize if sum is not close to 1
        if (sum > 0 && Math.abs(sum - 1.0) > 1e-6) {
            for (int i = 0; i < probs.length; i++) {
                probs[i] /= sum;
            }
        } else if (sum == 0) {
            // Uniform distribution fallback
            double uniform = 1.0 / probs.length;
            Arrays.fill(probs, uniform);
        }
    }
}
