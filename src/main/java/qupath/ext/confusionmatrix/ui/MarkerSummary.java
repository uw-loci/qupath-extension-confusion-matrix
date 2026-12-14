package qupath.ext.confusionmatrix.ui;

import java.util.Locale;
import java.util.Map;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import qupath.ext.confusionmatrix.core.MultiClassConfusionMatrix;

/**
 * Table of per-marker results for marker mode (Split classes ticked). Each marker's
 * matrix has the classes "marker+" (index 0) and "marker-" (index 1).
 */
final class MarkerSummary {

    private MarkerSummary() {}

    /**
     * Builds the summary table.
     *
     * @param markers one 2 x 2 matrix per marker
     * @return a panel with a header and one row per marker
     */
    static VBox create(Map<String, MultiClassConfusionMatrix> markers) {
        Label header = new Label("Markers");
        header.setFont(Font.font("Arial", FontWeight.BOLD, 14));
        Label note = new Label("Each marker is scored as positive or negative on every labeled cell. "
                + "A marker missing from a class counts as negative.");
        note.setWrapText(true);
        note.setMaxWidth(360);
        note.setStyle("-fx-text-fill: #666; -fx-font-size: 10px;");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(3);
        grid.setPadding(new Insets(0, 0, 0, 10));
        String[] columns = {"Marker", "N+", "Sens", "Spec", "Prec", "F1"};
        String[] tips = {
            "Component of the class names",
            "Labeled cells whose ground truth has this marker",
            "Sensitivity (recall): TP / (TP + FN)",
            "Specificity: TN / (TN + FP)",
            "Precision: TP / (TP + FP)",
            "F1: harmonic mean of precision and sensitivity"
        };
        for (int c = 0; c < columns.length; c++) {
            Label l = new Label(columns[c]);
            l.setFont(Font.font("Arial", FontWeight.BOLD, 11));
            l.setTooltip(new Tooltip(tips[c]));
            grid.add(l, c, 0);
        }
        int row = 1;
        for (var entry : markers.entrySet()) {
            MultiClassConfusionMatrix m = entry.getValue();
            grid.add(new Label(entry.getKey()), 0, row);
            grid.add(new Label(Integer.toString(m.getActualTotal(0))), 1, row);
            grid.add(new Label(format(m.getActualTotal(0) > 0, m.getRecall(0))), 2, row);
            grid.add(new Label(format(m.getActualTotal(1) > 0, m.getRecall(1))), 3, row);
            grid.add(new Label(format(m.getPredictedTotal(0) > 0, m.getPrecision(0))), 4, row);
            grid.add(new Label(format(m.getActualTotal(0) > 0, m.getF1Score(0))), 5, row);
            row++;
        }
        return new VBox(5, header, note, grid);
    }

    private static String format(boolean defined, double value) {
        return defined ? String.format(Locale.ROOT, "%.2f", value) : "n/a";
    }
}
