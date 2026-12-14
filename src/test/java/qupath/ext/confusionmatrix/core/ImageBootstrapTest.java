package qupath.ext.confusionmatrix.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import qupath.ext.confusionmatrix.analysis.ImageAnalysisResult;
import qupath.ext.confusionmatrix.analysis.ProjectAnalysisResult;

/**
 * Resampling whole images: the interval reflects how much images differ, which
 * resampling pooled cells cannot show.
 */
class ImageBootstrapTest {

    private static final List<String> CLASSES = List.of("A", "B");

    /** An image with 200 labeled cells and the given number correct. */
    private static int[][] image(int correct) {
        int wrong = 200 - correct;
        return new int[][] {{100 - wrong / 2, wrong / 2}, {wrong - wrong / 2, 100 - (wrong - wrong / 2)}};
    }

    @Test
    void identicalImagesGiveAZeroWidthInterval() {
        List<int[][]> images = List.of(image(180), image(180), image(180), image(180));

        BootstrapResult r = new BootstrapAnalyzer(500, 0.95).analyzeImages(CLASSES, images);

        double[] ci = r.getConfidenceInterval(BootstrapAnalyzer.ACCURACY);
        assertEquals(0.9, ci[0], 1e-12);
        assertEquals(0.9, ci[1], 1e-12);
        assertEquals("images", r.getResamplingUnit());
        assertEquals(4, r.getResampledUnits());
    }

    @Test
    void differentImagesGiveAWiderIntervalThanPooledCells() {
        List<int[][]> images = List.of(image(196), image(190), image(150), image(120), image(198), image(170));
        int[][] pooled = new int[2][2];
        for (int[][] m : images) {
            for (int i = 0; i < 2; i++) {
                for (int j = 0; j < 2; j++) {
                    pooled[i][j] += m[i][j];
                }
            }
        }

        BootstrapResult byImage = new BootstrapAnalyzer(1000, 0.95).analyzeImages(CLASSES, images);
        BootstrapResult byCell = new BootstrapAnalyzer(1000, 0.95)
                .analyze(MultiClassConfusionMatrix.fromCounts(CLASSES, pooled, 0, 1200));

        double[] img = byImage.getConfidenceInterval(BootstrapAnalyzer.ACCURACY);
        double[] cell = byCell.getConfidenceInterval(BootstrapAnalyzer.ACCURACY);
        assertThat(img[1] - img[0]).isGreaterThan(2 * (cell[1] - cell[0]));
        assertEquals("cells", byCell.getResamplingUnit());
        assertEquals(1200, byCell.getResampledUnits());
    }

    @Test
    void resultsRepeat() {
        List<int[][]> images = List.of(image(196), image(150), image(120), image(170));
        double[] a = new BootstrapAnalyzer(300, 0.95).analyzeImages(CLASSES, images)
                .getConfidenceInterval(BootstrapAnalyzer.MCC);
        double[] b = new BootstrapAnalyzer(300, 0.95).analyzeImages(CLASSES, images)
                .getConfidenceInterval(BootstrapAnalyzer.MCC);
        assertArrayEquals(a, b);
    }

    @Test
    void pooledResultGivesEachImagesCountsOnThePooledClasses() {
        List<ImageAnalysisResult> results = new ArrayList<>();
        results.add(new ImageAnalysisResult(null, MultiClassConfusionMatrix.fromCounts(
                List.of("A", "B", "None"), new int[][] {{5, 1, 2}, {0, 4, 0}, {0, 0, 0}}, 0, 12)));
        results.add(new ImageAnalysisResult(null, null));
        results.add(new ImageAnalysisResult(null, MultiClassConfusionMatrix.fromCounts(
                CLASSES, new int[][] {{3, 0}, {1, 6}}, 0, 10)));

        ProjectAnalysisResult pooled = ProjectAnalysisResult.aggregate(results, CLASSES, 0);
        List<int[][]> perImage = pooled.getPerImageCounts();

        assertEquals(2, perImage.size());
        assertArrayEquals(new int[] {5, 1, 2}, perImage.get(0)[0]);
        assertArrayEquals(new int[] {1, 6, 0}, perImage.get(1)[1]);
    }
}
