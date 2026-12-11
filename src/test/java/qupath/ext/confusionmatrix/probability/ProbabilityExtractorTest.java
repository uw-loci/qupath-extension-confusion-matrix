package qupath.ext.confusionmatrix.probability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.bytedeco.opencv.global.opencv_core;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_ml.ANN_MLP;
import org.bytedeco.opencv.opencv_ml.RTrees;
import org.bytedeco.opencv.opencv_ml.StatModel;
import org.junit.jupiter.api.Test;
import qupath.opencv.ml.OpenCVClassifiers;

/**
 * The probabilities used for log-loss, Brier, AUC and calibration must be the
 * classifier's own per-class probabilities, not one-hot labels or raw outputs.
 */
class ProbabilityExtractorTest {

    private static final int N = 300;
    private static final int K = 3;

    private static Mat samples() {
        Random r = new Random(1);
        Mat samples = new Mat(N, 2, opencv_core.CV_32F);
        var si = samples.createIndexer();
        for (int i = 0; i < N; i++) {
            int c = i % K;
            si.putDouble(new long[] {i, 0}, c + r.nextGaussian());
            si.putDouble(new long[] {i, 1}, c * 0.5 + r.nextGaussian());
        }
        si.close();
        return samples;
    }

    private static OpenCVClassifiers.OpenCVStatModel trained(Class<? extends StatModel> type, Mat samples) {
        Mat targets = new Mat(N, 1, opencv_core.CV_32S);
        var ti = targets.createIndexer();
        for (int i = 0; i < N; i++) {
            ti.putDouble(new long[] {i, 0}, i % K);
        }
        ti.close();
        var model = OpenCVClassifiers.createStatModel(type);
        model.train(model.createTrainData(samples, targets, null, false));
        return model;
    }

    private static double[][] qupathProbabilities(OpenCVClassifiers.OpenCVStatModel model, Mat samples) {
        double[][] out = new double[N][K];
        try (Mat results = new Mat(); Mat probabilities = new Mat()) {
            model.predict(samples, results, probabilities);
            var pi = probabilities.createIndexer();
            for (int i = 0; i < N; i++) {
                for (int c = 0; c < K; c++) {
                    out[i][c] = pi.getDouble(new long[] {i, c});
                }
            }
            pi.close();
        }
        return out;
    }

    @Test
    void randomTreesGiveVoteFractionsNotOneHotLabels() {
        Mat samples = samples();
        var model = trained(RTrees.class, samples);
        double[][] expected = qupathProbabilities(model, samples);
        double[][] actual = ProbabilityExtractor.predictProbabilities(model, samples, K);
        assertNotNull(actual);
        int notOneHot = 0;
        for (int i = 0; i < N; i++) {
            double max = 0;
            for (int c = 0; c < K; c++) {
                assertEquals(expected[i][c], actual[i][c], 1e-6, "row " + i + " class " + c);
                max = Math.max(max, actual[i][c]);
            }
            if (max < 1.0) {
                notOneHot++;
            }
        }
        assertTrue(notOneHot > 0, "every row was one-hot");
    }

    @Test
    void neuralNetworkGivesQuPathProbabilitiesNotRawOutputs() {
        Mat samples = samples();
        var model = trained(ANN_MLP.class, samples);
        double[][] expected = qupathProbabilities(model, samples);
        double[][] actual = ProbabilityExtractor.predictProbabilities(model, samples, K);
        assertNotNull(actual);
        for (int i = 0; i < N; i++) {
            for (int c = 0; c < K; c++) {
                assertEquals(expected[i][c], actual[i][c], 1e-6, "row " + i + " class " + c);
            }
        }
    }
}
