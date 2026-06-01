# Probability Metrics Tab

The **Probability Metrics** tab provides deeper insight into classifier confidence by extracting per-class probability vectors from trained classifiers and computing calibration and ranking metrics.

While the **Classification Metrics** tab evaluates hard predictions (which class was chosen), the Probability Metrics tab evaluates **how confident** the classifier was in those predictions.

![Probability Metrics tab: a classifier JSON file selector at the top, Overall Metrics (Log-Loss, Brier Score, Macro AUC-ROC, Macro PR-AUC), a Per-Class Metrics table of AUC-ROC and PR-AUC values, and collapsible per-class Calibration tables](images/probability-metrics-tab.png)

## Getting Started

### Prerequisites

1. An open image with classified cells/detections
2. Ground truth point annotations with class labels (same as for the confusion matrix)
3. A trained **OpenCV ML classifier** saved as a `.json` file (e.g., RTrees, ANN_MLP)

### Step-by-Step

1. Open **Extensions > Confusion Matrix > Analyze Current Image...**
2. Click the **Probability Metrics** tab (second tab)
3. Click **Browse...** to select your classifier `.json` file
   - The browser defaults to `<project>/classifiers/object_classifiers/`
4. Click **Extract** to run the extraction and metric computation
5. Review the results in the three sections below
6. Optionally click **Export CSV...** to save results

## Metrics Explained

### Overall Metrics

| Metric | Range | Better | Description |
|--------|-------|--------|-------------|
| **Log-Loss** | [0, inf) | Lower | Cross-entropy loss. Measures how well predicted probabilities match true labels. A classifier that assigns probability 1.0 to the correct class on every object scores 0. Heavily penalizes confident wrong predictions. |
| **Brier Score** | [0, 2] | Lower | Mean squared error of probability estimates across all classes. Less sensitive to extreme predictions than log-loss. |
| **Macro AUC-ROC** | [0, 1] | Higher | Average area under the ROC curve across all classes (one-vs-rest). Measures the classifier's ability to discriminate each class from the rest. 0.5 = random, 1.0 = perfect separation. |
| **Macro PR-AUC** | [0, 1] | Higher | Average area under the precision-recall curve. More informative than AUC-ROC when classes are imbalanced. |

### Per-Class Metrics

For each class, the tab shows:

- **AUC-ROC**: How well the classifier separates this class from all others based on predicted probability. A class with AUC-ROC of 0.98 means the classifier almost always assigns higher probability to true members of that class than to non-members.

- **PR-AUC**: How well the classifier performs at finding members of this class while maintaining precision. Particularly useful for rare classes where AUC-ROC can be optimistic.

**N/A values** appear when a class has zero positive or zero negative examples in the ground truth, making AUC computation undefined.

### Calibration

Calibration measures whether predicted probabilities match observed frequencies. For example, among all objects where the classifier predicts "Tumor" with probability 0.7-0.8, approximately 70-80% should actually be Tumor.

Each class has a collapsible calibration table with 10 bins:

| Column | Description |
|--------|-------------|
| **Bin** | Probability range (e.g., 0.0-0.1) |
| **Predicted** | Average predicted probability in this bin |
| **Actual** | Fraction of samples in this bin that actually belong to the class |
| **Count** | Number of samples falling in this bin |

**Interpreting calibration:**
- **Well-calibrated**: Predicted and Actual values are close in each bin
- **Overconfident**: Predicted > Actual (classifier is too sure)
- **Underconfident**: Predicted < Actual (classifier is too cautious)
- Bins with large gaps (>0.1) and sufficient samples (>=5) are highlighted in orange

## Supported Classifiers

| Classifier Type | Supported | Notes |
|----------------|-----------|-------|
| **OpenCV ML** (RTrees, ANN_MLP, etc.) | Yes | Probabilities extracted via internal model prediction |
| **DNN / Deep Learning** | No | Would require re-running inference on all patches; too expensive |
| **Threshold-based** | No | No probability output available |

If existing probability measurements are already stored on objects (as `"Classifier: ClassName"` measurement values), those are read directly without needing reflection.

## CSV Export Format

The exported CSV contains four sections:

1. **Overall Metrics** - Log-loss, Brier score, macro AUC values
2. **Per-Class AUC Metrics** - AUC-ROC and PR-AUC for each class
3. **Calibration Data** - Per-class calibration bins with predicted vs actual frequencies

## When to Use Probability Metrics

### Use alongside the confusion matrix when:

- **Comparing classifiers**: Two classifiers with similar accuracy may have very different probability calibration. Better-calibrated classifiers are more trustworthy.
- **Setting decision thresholds**: If you plan to use probability thresholds (e.g., "only accept predictions with >80% confidence"), calibration tells you whether those thresholds are meaningful.
- **Identifying overconfident predictions**: A classifier may be accurate but overconfident, assigning near-1.0 probabilities even when uncertain. Calibration reveals this.
- **Evaluating rare classes**: PR-AUC is more informative than accuracy for rare classes where the classifier could achieve high accuracy by simply predicting "not this class."

### Probability metrics are NOT useful when:

- The classifier does not produce meaningful probabilities (e.g., some threshold-based classifiers)
- You only care about the final hard classification decision
- The classifier was already calibrated using Platt scaling or similar post-hoc calibration

## Troubleshooting

| Issue | Solution |
|-------|----------|
| "Only OpenCV ML classifiers are supported" | The selected classifier is not an OpenCV ML type. DNN and other classifier types are not currently supported. |
| "Could not access classifier internals (QuPath version change?)" | The internal structure of the classifier class has changed. This may happen after a QuPath update. Report the issue. |
| "Java security policy prevents access" | The JVM security policy blocks reflective access to classifier fields. This is uncommon in standard QuPath installations. |
| "No ground truth found" | Add point annotations with class labels to the image. These serve as ground truth for metric computation. |
| "No objects had both probabilities and ground truth" | The classifier's class names don't match the point annotation class names, or no classified cells contain ground truth points. |
| N/A for AUC values | The class has either zero positive or zero negative ground truth examples. Add more ground truth annotations. |
