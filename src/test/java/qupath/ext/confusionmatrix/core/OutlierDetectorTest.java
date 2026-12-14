package qupath.ext.confusionmatrix.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import qupath.ext.confusionmatrix.analysis.ImageAnalysisResult;

/**
 * An image is flagged only when it fails the statistical rule AND lies at least the
 * minimum gap below the mean, and the flag explains itself.
 */
class OutlierDetectorTest {

    /** One image with the given accuracy, from 1000 labeled cells in two classes. */
    private static ImageAnalysisResult image(int correctPerMille) {
        int wrong = 1000 - correctPerMille;
        int[][] counts = {{500 - wrong / 2, wrong / 2}, {wrong - wrong / 2, 500 - (wrong - wrong / 2)}};
        return new ImageAnalysisResult(null, MultiClassConfusionMatrix.fromCounts(List.of("A", "B"), counts, 0, 1000));
    }

    private static List<ImageAnalysisResult> images(int... accuracies) {
        List<ImageAnalysisResult> list = new ArrayList<>();
        for (int a : accuracies) {
            list.add(image(a));
        }
        return list;
    }

    @Test
    void aSmallDifferenceIsNotFlagged() {
        List<ImageAnalysisResult> results = images(970, 980, 980, 980, 980, 980, 980, 960);

        OutlierDetector.detectOutliers(results, Set.of("accuracy"), OutlierDetector.Method.ZSCORE_2, 0.05);

        assertThat(results).noneMatch(ImageAnalysisResult::isOutlier);
    }

    @Test
    void aLargeDifferenceIsFlaggedWithItsReason() {
        List<ImageAnalysisResult> results = images(970, 980, 980, 980, 980, 980, 980, 800);

        OutlierDetector.detectOutliers(results, Set.of("accuracy"), OutlierDetector.Method.ZSCORE_2, 0.05);

        ImageAnalysisResult low = results.get(7);
        assertThat(low.isOutlierFor("accuracy")).isTrue();
        assertThat(results.subList(0, 7)).noneMatch(ImageAnalysisResult::isOutlier);
        assertThat(low.getOutlierReasons().get("accuracy"))
                .contains("0.800")
                .contains("range 0.800-0.980")
                .contains("2 SD")
                .contains("at least 0.05 below");
        OutlierDetector.detectOutliers(results, Set.of("accuracy"), OutlierDetector.Method.ZSCORE_2, 0.005);
        assertThat(low.getOutlierReasons().get("accuracy")).contains("at least 0.005 below");
    }

    @Test
    void theGapAppliesToTheIqrRuleToo() {
        List<ImageAnalysisResult> results = images(970, 975, 980, 985, 990, 995, 980, 930);

        OutlierDetector.detectOutliers(results, Set.of("accuracy"), OutlierDetector.Method.IQR, 0.05);
        assertThat(results).noneMatch(ImageAnalysisResult::isOutlier);

        OutlierDetector.detectOutliers(results, Set.of("accuracy"), OutlierDetector.Method.IQR, 0.01);
        assertThat(results.get(7).isOutlierFor("accuracy")).isTrue();
    }
}
