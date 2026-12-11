# Probability Metrics Tab

The **Classification Metrics** tab scores the class each cell was given. The **Probability Metrics** tab scores the per-class probabilities behind that choice: whether the correct class received a high probability, and whether a probability of 0.7 means the classifier is right about 70% of the time.

![Probability Metrics tab: a classifier file selector at the top, overall metrics (Log-Loss, Brier Score, Macro AUC-ROC, Macro PR-AUC), a per-class table of AUC-ROC and PR-AUC values, and collapsible per-class calibration tables](images/probability-metrics-tab.png)

## Requirements

- An open image with classified cells and ground truth annotations, as for the confusion matrix (points or classified areas).
- The object classifier saved as a `.json` file. It must be an OpenCV machine-learning classifier that reports class probabilities, such as Random Trees or an artificial neural network (ANN_MLP). Other classifier types are refused with a message.

This tab always scores cell objects under their full class names. The **All Detections** and **Split classes** boxes and the class checkboxes on the first tab do not apply here.

## Steps

1. Open `Extensions > Confusion Matrix > Analyze Confusion Matrix` and select the **Probability Metrics** tab.
2. Click **Browse...** and choose the classifier `.json` file. The browser starts in the project's `classifiers/object_classifiers/` folder.
3. Click **Extract**. The extension runs the classifier on every cell of the image and computes the metrics below for the cells that have ground truth.
4. Optionally click **Export CSV...**.

## Where the probabilities come from

The extension asks QuPath's classifier for its per-class probabilities, the same values QuPath reports for that classifier type. For Random Trees these are the fraction of trees that voted for each class. Negative values are set to 0, and each cell's probabilities are rescaled to sum to 1.

## Metrics

| Metric | Range | Better | Definition |
|---|---|---|---|
| Log-loss | 0 and up | Lower | Mean of -ln(probability given to the true class). Probabilities are clipped to [1e-15, 1 - 1e-15]. |
| Brier score | 0 to 2 | Lower | Mean over cells of the sum over classes of (probability - 1 if true class, else 0)^2 (Brier 1950). |
| AUC-ROC, per class | 0 to 1 | Higher | Area under the one-vs-rest ROC curve by the trapezoidal rule; cells with equal probability share one threshold, so ties count one half (Fawcett 2006). 0.5 means no separation. |
| PR-AUC, per class | 0 to 1 | Higher | Average precision: the sum over distinct probability thresholds of recall gained x precision at that threshold (Davis and Goadrich 2006). |
| Macro AUC-ROC, macro PR-AUC | 0 to 1 | Higher | Unweighted mean over classes. |

A class with no positive or no negative ground-truth cells has an undefined AUC, shown as **N/A**; the macro value is then N/A as well.

### Calibration

Each class has a calibration table with 10 equal-width bins of predicted probability (Niculescu-Mizil and Caruana 2005). For each bin it lists the mean predicted probability, the fraction of its cells that truly belong to the class, and the number of cells. A bin is highlighted when the two differ by more than 0.1 and it holds at least 5 cells. Predicted above actual means overconfident; below means underconfident.

## CSV export

A header (image, classifier, date, number of cells and classes) followed by three sections: the overall metrics, the per-class AUC-ROC and PR-AUC, and the calibration bins for every class.

## References

- Brier GW (1950). Verification of forecasts expressed in terms of probability. *Monthly Weather Review* 78:1-3. [doi:10.1175/1520-0493(1950)078&lt;0001:VOFEIT&gt;2.0.CO;2](https://doi.org/10.1175/1520-0493%281950%29078%3C0001%3AVOFEIT%3E2.0.CO%3B2)
- Fawcett T (2006). An introduction to ROC analysis. *Pattern Recognition Letters* 27:861-874. [doi:10.1016/j.patrec.2005.10.010](https://doi.org/10.1016/j.patrec.2005.10.010)
- Davis J, Goadrich M (2006). The relationship between precision-recall and ROC curves. *Proceedings of ICML 2006*, 233-240. [doi:10.1145/1143844.1143874](https://doi.org/10.1145/1143844.1143874)
- Niculescu-Mizil A, Caruana R (2005). Predicting good probabilities with supervised learning. *Proceedings of ICML 2005*, 625-632. [doi:10.1145/1102351.1102430](https://doi.org/10.1145/1102351.1102430)
