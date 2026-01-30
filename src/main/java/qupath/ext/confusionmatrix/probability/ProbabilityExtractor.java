package qupath.ext.confusionmatrix.probability;

import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_ml.StatModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.lib.classifiers.object.ObjectClassifier;
import qupath.lib.classifiers.object.ObjectClassifiers;
import qupath.lib.images.ImageData;
import qupath.lib.objects.PathObject;
import qupath.lib.objects.classes.PathClass;
import qupath.opencv.ml.objects.features.FeatureExtractor;

import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.*;

/**
 * Extracts per-class probability vectors from QuPath classifiers using reflection.
 * <p>
 * This class supports OpenCV ML-based classifiers (RTrees, ANN_MLP, etc.) by
 * reflecting into the internal structure to access the OpenCV StatModel's
 * {@code predict} method with probability output.
 * <p>
 * <b>Forward-compatibility:</b> Before using reflection, this class checks whether
 * probability measurements already exist on the objects (e.g., "Classifier: ClassName").
 * If found, those are read directly without reflection.
 * <p>
 * <b>Supported classifiers:</b> OpenCVMLClassifier only. DNN classifiers show an
 * explanatory message (different architecture).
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
     * Extracts probability vectors from the given classifier for all detection objects
     * in the image.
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
            return new ExtractionResult.Failure("No classifier path specified.");
        }
        if (imageData == null) {
            return new ExtractionResult.Failure("No image data available.");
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
            return new ExtractionResult.Failure("Classifier file could not be read.");
        }

        String classifierClassName = classifier.getClass().getName();
        String classifierName = classifierPath.getFileName().toString();

        // Check for DNN classifiers
        if (classifierClassName.contains("Djl") || classifierClassName.contains("DNN")
                || classifierClassName.contains("Dnn")) {
            return new ExtractionResult.Failure(
                    "DNN classifiers are not yet supported for probability extraction.\n" +
                    "DNN classifiers use a different architecture that would require\n" +
                    "re-running inference on all image patches, which is too expensive.");
        }

        // Check for OpenCVMLClassifier
        if (!classifierClassName.equals(OPENCV_ML_CLASSIFIER_CLASS)) {
            return new ExtractionResult.Failure(
                    "Only OpenCV ML classifiers are supported for probability extraction.\n" +
                    "Detected classifier type: " + classifierClassName);
        }

        // Get objects to process
        List<PathObject> objects = new ArrayList<>(useAllDetections
                ? imageData.getHierarchy().getDetectionObjects()
                : imageData.getHierarchy().getCellObjects());

        if (objects.isEmpty()) {
            String objectType = useAllDetections ? "detections" : "cells";
            return new ExtractionResult.Failure("No " + objectType + " found in the image.");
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
     * Checks if probability measurements already exist as measurement values on the objects.
     * QuPath stores these as "Classifier: ClassName" measurements when available.
     *
     * @return ProbabilityResult if measurements found, null otherwise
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
                return new ExtractionResult.Failure(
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
                return new ExtractionResult.Failure(
                        "Could not access classifier internals (QuPath version change?).\n" +
                        "Field 'featureExtractor' not found.");
            }
            featureExtractorField.setAccessible(true);
            @SuppressWarnings("unchecked")
            FeatureExtractor<BufferedImage> featureExtractor =
                    (FeatureExtractor<BufferedImage>) featureExtractorField.get(classifier);

            // 3. Get the OpenCV classifier (StatModel wrapper)
            Field cvClassifierField = findField(classifierClass, "classifier");
            if (cvClassifierField == null) {
                return new ExtractionResult.Failure(
                        "Could not access classifier internals (QuPath version change?).\n" +
                        "Field 'classifier' not found.");
            }
            cvClassifierField.setAccessible(true);
            Object cvClassifier = cvClassifierField.get(classifier);

            // The cvClassifier should have a getStatModel() or similar method, or be a wrapper
            // around OpenCV's StatModel. We need to call predict(samples, results, probabilities).
            // The internal classifier is typically an OpenCVClassifier that wraps a StatModel.
            StatModel statModel = extractStatModel(cvClassifier);
            if (statModel == null) {
                return new ExtractionResult.Failure(
                        "Could not extract OpenCV StatModel from classifier internals.\n" +
                        "The classifier structure may have changed.");
            }

            // 4. Extract features for all objects
            int nFeatures = featureExtractor.nFeatures();
            int nObjects = objects.size();
            int k = classNames.size();

            logger.info("Extracting features for {} objects ({} features, {} classes)",
                    nObjects, nFeatures, k);

            // Extract features into a float array
            float[] featureBuffer = new float[nObjects * nFeatures];
            featureExtractor.extractFeatures(imageData, objects, featureBuffer);

            // 5. Create OpenCV Mat for samples and predict with probabilities
            Map<PathObject, double[]> probMap = new LinkedHashMap<>();

            try (Mat samples = new Mat(nObjects, nFeatures, org.bytedeco.opencv.global.opencv_core.CV_32F);
                 Mat results = new Mat();
                 Mat probabilities = new Mat()) {

                // Fill samples Mat from feature buffer
                var samplesIndexer = samples.createIndexer();
                for (int i = 0; i < nObjects; i++) {
                    for (int j = 0; j < nFeatures; j++) {
                        samplesIndexer.putDouble(new long[]{i, j}, featureBuffer[i * nFeatures + j]);
                    }
                }
                samplesIndexer.close();

                // Call predict with probabilities flag
                // StatModel.RAW_OUTPUT = 0, StatModel.COMPRESSED_INPUT = 1, etc.
                // For probability output, we pass the probabilities Mat (non-null)
                statModel.predict(samples, results, StatModel.RAW_OUTPUT);

                // For some models (RTrees, etc.), we need to call a different method
                // Try to get probabilities from the prediction
                // RTrees store votes in the results; we may need to normalize
                extractProbabilitiesFromPrediction(statModel, samples, results,
                        probabilities, objects, k, probMap);
            }

            if (probMap.isEmpty()) {
                return new ExtractionResult.Failure(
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
     * Extracts the OpenCV StatModel from the internal classifier wrapper.
     */
    private static StatModel extractStatModel(Object cvClassifier) {
        if (cvClassifier instanceof StatModel sm) {
            return sm;
        }

        // Try to find a StatModel field or getStatModel() method
        try {
            // Try getStatModel() method first
            var method = cvClassifier.getClass().getMethod("getStatModel");
            Object result = method.invoke(cvClassifier);
            if (result instanceof StatModel sm) {
                return sm;
            }
        } catch (NoSuchMethodException ignored) {
            // Try field access
        } catch (Exception e) {
            logger.debug("getStatModel() failed: {}", e.getMessage());
        }

        // Try reflecting into common field names
        for (String fieldName : new String[]{"statModel", "model", "classifier"}) {
            try {
                Field field = findField(cvClassifier.getClass(), fieldName);
                if (field != null) {
                    field.setAccessible(true);
                    Object fieldValue = field.get(cvClassifier);
                    if (fieldValue instanceof StatModel sm) {
                        return sm;
                    }
                    // Recurse one level
                    if (fieldValue != null) {
                        StatModel nested = extractStatModel(fieldValue);
                        if (nested != null) return nested;
                    }
                }
            } catch (Exception e) {
                logger.debug("Field {} access failed: {}", fieldName, e.getMessage());
            }
        }

        return null;
    }

    /**
     * Extracts probability values from model prediction output.
     * <p>
     * Different OpenCV models produce probabilities differently:
     * - RTrees: votes per class (need normalization)
     * - ANN_MLP: direct probability output
     * - Others: may need special handling
     */
    private static void extractProbabilitiesFromPrediction(
            StatModel statModel,
            Mat samples, Mat results, Mat probabilities,
            List<PathObject> objects, int numClasses,
            Map<PathObject, double[]> probMap) {

        int nObjects = objects.size();
        String modelType = statModel.getClass().getSimpleName();

        // Try to predict one sample at a time to get per-sample probabilities
        // This is more reliable than batch prediction for probability extraction
        try (Mat singleSample = new Mat(1, samples.cols(), samples.type());
             Mat singleResult = new Mat();
             Mat singleProbs = new Mat()) {

            var samplesIndexer = samples.createIndexer();

            for (int i = 0; i < nObjects; i++) {
                // Copy single row
                var singleIndexer = singleSample.createIndexer();
                for (int j = 0; j < samples.cols(); j++) {
                    singleIndexer.putDouble(new long[]{0, j},
                            samplesIndexer.getDouble(new long[]{i, j}));
                }
                singleIndexer.close();

                // Predict with default flags to get probabilities if available
                float prediction = statModel.predict(singleSample, singleResult, 0);

                // Check if singleResult has multiple columns (probability output)
                double[] probs = new double[numClasses];

                if (singleResult.cols() >= numClasses) {
                    // Model produced per-class output (e.g., ANN_MLP, RTrees votes)
                    var resultIndexer = singleResult.createIndexer();
                    for (int c = 0; c < numClasses; c++) {
                        probs[c] = resultIndexer.getDouble(new long[]{0, c});
                    }
                    resultIndexer.close();
                } else if (singleResult.cols() == 1) {
                    // Single output - try RAW_OUTPUT mode for vote counts
                    try (Mat rawResult = new Mat()) {
                        statModel.predict(singleSample, rawResult, StatModel.RAW_OUTPUT);
                        if (rawResult.cols() >= numClasses) {
                            var rawIndexer = rawResult.createIndexer();
                            for (int c = 0; c < numClasses; c++) {
                                probs[c] = rawIndexer.getDouble(new long[]{0, c});
                            }
                            rawIndexer.close();
                        } else {
                            // Fallback: one-hot encode the predicted class
                            int predicted = Math.round(prediction);
                            if (predicted >= 0 && predicted < numClasses) {
                                probs[predicted] = 1.0;
                            }
                        }
                    }
                }

                probMap.put(objects.get(i), probs);
            }

            samplesIndexer.close();
        }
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
