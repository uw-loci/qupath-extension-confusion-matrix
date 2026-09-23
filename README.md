# QuPath Extension: Confusion Matrix

Interactive multi-class confusion matrix analysis for evaluating cell classifier performance in QuPath.

## Overview

This extension produces publication- and grant-ready accuracy numbers for QuPath cell classifiers. You mark a sample of cells with their correct class (the "ground truth," using points or drawn regions), and the extension compares those labels against your classifier's predictions to report how often it agrees, where it confuses one class for another, and how confident those numbers are. It works on a single image or across an entire project, supports any number of classes, handles composite labels like "Macrophage: FoxP3," and -- for OpenCV ML classifiers -- evaluates whether the predicted probabilities themselves are trustworthy, not just the final class assignment.

**Key Features:**

*Accuracy you can cite:*
- Per-class precision, recall, specificity, F1, and overall accuracy, with **bootstrap confidence intervals** on every metric (so you can write "F1 = 0.87, 95% CI [0.82, 0.91]" instead of a single point estimate)
- **Probability metrics tab** for OpenCV ML classifiers -- log-loss, Brier score, AUC-ROC, PR-AUC, and calibration analysis to check whether predicted probabilities are well-calibrated, not just whether the top class is correct
- **N x N confusion matrix** for any number of classes, including **composite classifications** (e.g., "Macrophage: FoxP3")
- CSV export of the matrix and all metrics for downstream analysis or figures

*Single image or whole project:*
- **Single-image and project-wide analysis modes**, with a **per-image breakdown** showing each image's contribution to the aggregated result
- **Statistical outlier detection** flags images whose accuracy diverges from the project as a whole
- Automatic class discovery from both detected cells and ground truth annotations, with class-mismatch warnings when the two sets disagree

*Flexible ground truth and interaction:*
- Ground truth from **point annotations or classified area annotations** (rectangles, polygons, freehand) -- useful when point-clicking every cell isn't practical
- **Interactive matrix** -- click any cell of the confusion matrix to highlight the corresponding cells in the QuPath viewer and inspect misclassifications directly
- Verbose logging mode and processing-time display for transparency on long runs

## Requirements

- QuPath v0.7.0 or later
- Detected cells with classifications
- Ground truth annotations (point annotations and/or classified area annotations)
- For probability metrics: a trained OpenCV ML classifier (JSON file in project classifiers folder)

## Installation

1. Download the latest release JAR from the [Releases](https://github.com/kgallik/QuPath_Confusion_Matrix_Extension/releases) page
2. Drag and drop the JAR file onto the QuPath window, or copy it to your QuPath extensions folder

---

## Quick Start

### Single Image Analysis
1. **Detect cells** in your image (Analyze > Cell detection)
2. **Classify cells** using a trained classifier
3. **Add ground truth annotations** (point annotations inside cells, or classified area annotations covering cells)
4. **Assign classifications** to annotations matching your cell classes
5. **Run analysis**: Extensions > Confusion Matrix > Analyze Current Image...

### Project-Wide Analysis
1. **Prepare multiple images** with detected cells, classifications, and ground truth annotations
2. **Open your project** in QuPath
3. **Run analysis**: Extensions > Confusion Matrix > Analyze Project...
4. **Select images** to include in the aggregated analysis
5. **Review outliers** - images with poor performance are automatically highlighted

---

## Comprehensive User Guide

### Preparing Your Data

#### Cell Detection and Classification

Before using the confusion matrix, you need:

1. **Detected cells**: Run cell detection (Analyze > Cell detection) to segment cells in your image
2. **Classified cells**: Apply a classifier to assign class labels to cells

**Common classification approaches in QuPath:**
- Object classifiers trained on cell measurements
- Pixel classifiers with cell detection
- Scripted classification based on marker intensity

#### Creating Ground Truth Annotations

Ground truth can be created using **point annotations** or **area annotations**:

**Option 1: Point annotations** (more specific)
1. Select the **Points** annotation tool in QuPath
2. Click inside cells to place point annotations
3. Assign classifications to points that match your cell classes

**Option 2: Area annotations** (broader coverage)
1. Draw rectangles, polygons, or freehand regions around groups of cells
2. Assign a classification to each region -- all cells whose centroids fall inside inherit that class
3. **Important:** Do not lock area annotations used as ground truth (locked annotations are treated as infrastructure and ignored)

When both types are present, **points take priority** -- a cell labeled by a point annotation will not be relabeled by an area annotation.

**Best practices for ground truth labeling:**
- For points: place clearly inside cells, not on boundaries
- For areas: ensure region boundaries are accurate -- cells are matched by centroid position
- Use the same class names as your classifier output
- Label a representative sample across all classes
- Include difficult/ambiguous cases for realistic evaluation

### Understanding Composite Classifications

QuPath supports **composite classifications** using the colon separator, e.g.:
- `Macrophage: FoxP3` (a Macrophage that is FoxP3 positive)
- `Tumor: Ki67` (a Tumor cell that is Ki67 positive)
- `Negative: CD8` (Negative for primary marker but CD8 positive)

The extension handles these in two modes:

**Full classification mode (default):**
- Each unique composite name is treated as a separate class
- `Macrophage: FoxP3` and `Negative: FoxP3` are different classes
- Best for evaluating the complete classifier output

**Split classification mode:**
- Check "Split classes" to separate composite names into components
- `Macrophage: FoxP3` becomes both "Macrophage" AND "FoxP3"
- Useful for evaluating individual markers across cell types

### The Dialog Interface

![Multi-Class Confusion Matrix window: class-selection checkboxes and warnings panel on the left, an 8-class color-coded matrix with cell counts in the center, and Overall, Macro, and Per-Class metrics with a Data Summary on the right](docs/images/multi-class-confusion-matrix.png)

#### Left Panel - Class Selection

- **Checkboxes**: Select which classes to include in the analysis
- **Select All / Select None**: Quick selection buttons
- **Warnings**: Shows classes that exist only in cells OR only in points

Classes shown are the **intersection** of cell classes and point annotation classes. If a class only appears in one, it will be listed in the warnings section.

#### Center - Confusion Matrix

The N x N matrix displays:
- **Rows**: Actual (ground truth) classes
- **Columns**: Predicted (classifier output) classes
- **Cell values**: Count of objects in each category
- **Diagonal cells** (blue/green): Correct predictions
- **Off-diagonal cells** (red/yellow): Misclassifications

**Interactions:**
- **Hover** over cells to highlight them
- **Click** any cell to select those objects in QuPath's viewer

#### Right Panel - Metrics

**Overall Metrics:**
- **Accuracy**: (Correct predictions) / (Total predictions)
- **Macro Precision**: Average precision across all classes
- **Macro Recall**: Average recall across all classes
- **Macro Specificity**: Average specificity across all classes
- **Macro F1**: Average F1 score across all classes

**Per-Class Metrics:**
- **P (Precision)**: Of all predictions for this class, what fraction was correct?
- **R (Recall)**: Of all actual instances of this class, what fraction was found?
- **S (Specificity)**: Of all instances NOT in this class, what fraction was correctly identified as not this class?
- **F1**: Harmonic mean of precision and recall

**Data Summary:**
- Total cells, labeled cells, unlabeled cells, and coverage percentage

#### Bottom Bar

- **Status**: Displays analysis status, cell counts, and processing time
- **Split classes**: Toggle composite classification handling
- **Verbose**: Enable detailed console logging with full metrics summary
- **Refresh**: Re-analyze after changes to annotations
- **Export CSV**: Save results to file
- **Documentation**: Link to this guide

### Exporting Results (Single Image)

Click **Export CSV** to save:
- Complete N x N confusion matrix with row/column totals
- Per-class precision, recall, specificity, F1, and support counts
- Overall metrics summary (accuracy, macro precision, recall, specificity, F1)
- Data summary with cell counts and coverage

The CSV file includes metadata (image name, date, number of classes) and is formatted for easy import into Excel, R, or Python.

---

## Project-Wide Analysis

The project analysis mode allows you to evaluate classifier performance across multiple images simultaneously, identifying problematic images and computing aggregate statistics.

### The Project Dialog Interface

#### Left Panel

**View Mode:**
- **Aggregated (All Selected)**: Shows combined confusion matrix across all selected images
- **Per-Image**: Select any analyzed image to view its individual confusion matrix

**Image Selection:**
- Checkboxes to include/exclude images from analysis
- Outlier images are highlighted in red/orange based on severity
- Hover over image names to see full path and outlier details

**Outlier Detection:**
- **Method**: Choose detection threshold (1.5 sigma, 2 sigma, 3 sigma, or IQR 1.5x)
- **Metrics**: Select which metrics trigger outlier flagging (Accuracy, Precision, Recall, Specificity, F1)
- Outliers are detected on the LOW end only (poor performance)

**Class Selection:**
- Shows union of all classes across all images
- Some classes may not be present in all images

#### Center - Confusion Matrix

Same as single-image mode, but:
- In aggregated view, values are summed across all selected images
- **Click cells** to select matching cells in the current viewer and navigate to one; click again to cycle to the next
- **Right-click cells** to open the per-image breakdown in a small always-on-top window that does not block the matrix
- Title indicates whether viewing aggregated or single-image data

#### Right Panel

**Aggregated Metrics:**
- Overall and per-class metrics computed from summed matrix
- Includes image count and outlier count

**Per-Image Summary Table:**
- Quick view of accuracy and F1 for each image
- Outlier values highlighted in red
- Cell counts per image

### Outlier Detection

Outlier detection helps identify images with anomalous performance that may indicate:
- Problems with ground truth labeling
- Unusual tissue or staining characteristics
- Classifier generalization issues
- Data quality problems

**Detection Methods:**
- **Z-score based**: Flags images with metrics more than N standard deviations below the mean
- **IQR based**: Flags images below Q1 - 1.5*IQR (Tukey's method)

Only low outliers are flagged (high accuracy is desirable, not anomalous).

### Exporting Project Results

Click **Export CSV** to save:
- Aggregated confusion matrix with row/column totals
- Aggregated per-class and overall metrics
- Data summary with total images, cells, and coverage
- Per-image summary table with metrics and outlier flags
- Individual confusion matrices for each image

### Class Handling Across Images

The extension uses the **union** of all classes across selected images:
- Classes present in any image are included
- Images without certain classes contribute 0 to those matrix cells
- This ensures all data is represented, even for rare classes

### Future Enhancements

**Result Caching**: Currently, analysis is re-run on each refresh. A future enhancement could cache per-image results and only re-analyze images whose annotations have changed. This would significantly improve performance for large projects with many images.

---

## Bootstrap Confidence Intervals

The extension computes **bootstrap confidence intervals** for all confusion matrix metrics, giving you a measure of statistical uncertainty beyond point estimates.

**How it works:**
- Resamples the matched cell-point pairs with replacement
- Recomputes the full confusion matrix and all metrics for each resample
- Reports 95% confidence intervals (2.5th and 97.5th percentiles)

**Metrics with confidence intervals:**
- Overall accuracy
- Per-class precision, recall, specificity, and F1

**Interpretation:**
- Narrow intervals indicate stable metric estimates
- Wide intervals suggest the metric is sensitive to which cells are included (small sample size or high variance)
- If a confidence interval for recall spans a wide range (e.g., 0.45-0.85), consider adding more ground truth for that class

---

## Probability Metrics Tab

The **Probability Metrics** tab provides deeper evaluation of classifier confidence by extracting per-class probability estimates from trained OpenCV ML classifiers.

![Probability Metrics tab showing the classifier JSON selector, Overall Metrics (Log-Loss, Brier Score, Macro AUC-ROC, Macro PR-AUC), a Per-Class Metrics table of AUC-ROC and PR-AUC values, and collapsible per-class Calibration tables](docs/images/probability-metrics-tab.png)

### Why Probability Metrics?

Standard confusion matrix metrics only consider the final predicted class. Probability metrics evaluate the classifier's *confidence*:
- A classifier that predicts "Tumor" with 99% confidence vs. 51% confidence both count as correct if the cell is a tumor -- but the 51% prediction indicates uncertainty
- Calibration analysis reveals whether a classifier's stated probabilities match reality
- AUC metrics evaluate ranking quality independent of the classification threshold

### How It Works

The extension uses a **reflection-based post-classification pass**:
1. Loads the same classifier JSON that QuPath used for classification
2. Extracts the internal feature extractor and ML model via reflection
3. Re-runs prediction with probability output enabled
4. Stores per-class probabilities as measurements on each object

**Forward-compatible design:** If a future QuPath version stores probability measurements natively (as `"Classifier: ClassName"` measurement keys), the extension detects these and skips the reflection step automatically.

### Using the Probability Metrics Tab

1. Open the Confusion Matrix dialog (Extensions > Confusion Matrix > Analyze Current Image...)
2. Switch to the **"Probability Metrics"** tab
3. **Browse** to select your classifier JSON file (typically in your project's `classifiers/` folder)
4. Click **"Extract"** to run the extraction (runs in background)
5. Review the results displayed below

### Metrics Provided

**Overall Metrics:**
- **Log-Loss (Cross-Entropy)**: Measures how well predicted probabilities match ground truth. Lower is better. Heavily penalizes confident wrong predictions.
- **Brier Score**: Mean squared error of probability estimates (range [0, 2]). Lower is better.
- **Macro AUC-ROC**: Average area under the ROC curve across all classes. Higher is better (1.0 = perfect ranking).
- **Macro PR-AUC**: Average area under the precision-recall curve. More informative than AUC-ROC for imbalanced classes.

**Per-Class Metrics:**
- **AUC-ROC**: One-vs-rest area under the ROC curve for each class
- **PR-AUC**: One-vs-rest area under the precision-recall curve for each class

**Calibration Analysis:**
- Per-class calibration across 10 probability bins
- Shows predicted probability vs. actual fraction for each bin
- Well-calibrated classifiers show predicted and actual values close together

### Limitations

- **OpenCV ML classifiers only**: Supports Random Trees, ANN_MLP, and other OpenCV StatModel-based classifiers. DNN classifiers are not supported (they would require re-reading all image patches).
- **Reflection dependency**: Accesses private fields in QuPath's `OpenCVMLClassifier`. Could break if field names change in future QuPath versions. The extension provides clear error messages if this occurs.
- **Double computation**: Features are extracted and prediction is run twice (once for the original classification, once for probability extraction). This is the tradeoff for not modifying QuPath core.

### Exporting Probability Metrics

Click **"Export CSV..."** in the Probability Metrics tab to save all results including overall metrics, per-class metrics, and calibration data.

---

## Important Considerations for Cell Classification

### Common Sources of Classification Error

When evaluating classifier performance, be aware of these common issues:

**Segmentation errors:**
- Cells that are over-segmented (split into multiple objects)
- Cells that are under-segmented (merged together)
- Incorrect cell boundaries affecting measurement accuracy

**Class imbalance:**
- Rare classes may have poor representation in training data
- Accuracy can be misleading when classes are highly imbalanced
- Consider per-class metrics (precision, recall) for imbalanced data

**Measurement variability:**
- Staining intensity variations across the tissue
- Focus quality differences in different regions
- Autofluorescence or background signal

**Annotation bias:**
- Ground truth labels may be biased toward obvious/easy cases
- Difficult cells may be systematically excluded
- Inter-annotator variability in subjective classifications

### Interpreting the Confusion Matrix

**Diagonal dominance**: A good classifier shows high values on the diagonal and low values elsewhere.

**Common patterns to look for:**
- **Symmetric off-diagonal**: Classes that are confused with each other in both directions
- **Asymmetric confusion**: Class A often mistaken for B, but not vice versa
- **Single column of errors**: Many classes being predicted as one dominant class

**Using the results:**
- Identify which classes are most often confused
- Examine misclassified cells by clicking on off-diagonal cells
- Consider whether misclassifications are due to classifier issues or ambiguous biology

### Statistical Considerations

**Sample size:**
- Small ground truth samples lead to unreliable metrics
- Consider confidence intervals for metrics with small class counts
- Rule of thumb: At least 30-50 examples per class for stable estimates

**Coverage:**
- Low coverage (% of cells with ground truth) may not represent the full dataset
- Ensure ground truth sampling covers different regions and conditions

**Cross-validation:**
- For robust evaluation, use separate training and test data
- The confusion matrix shows performance on labeled data only
- Consider whether ground truth distribution matches overall data

---

## Background: Confusion Matrices in Image Analysis

Confusion matrices are essential tools for evaluating classification performance in digital pathology and multiplex imaging. They help:

- Identify systematic errors in classifier training
- Compare different classification strategies
- Validate classifiers before large-scale analysis
- Communicate classifier performance to collaborators
- Understand which classes are being confused with each other

### Relevant Literature

For more background on classifier validation in digital pathology:

1. **Bankhead, P. et al. (2017).** QuPath: Open source software for digital pathology image analysis. *Scientific Reports*, 7:16878. [DOI: 10.1038/s41598-017-17204-5](https://doi.org/10.1038/s41598-017-17204-5)

2. **Sokolova, M. & Lapalme, G. (2009).** A systematic analysis of performance measures for classification tasks. *Information Processing & Management*, 45(4):427-437. [DOI: 10.1016/j.ipm.2009.03.002](https://doi.org/10.1016/j.ipm.2009.03.002)

3. **Powers, D.M.W. (2011).** Evaluation: From Precision, Recall and F-Measure to ROC, Informedness, Markedness & Correlation. *Journal of Machine Learning Technologies*, 2(1):37-63.

---

## Development

### Building from Source

```bash
cd qupath-extension-confusion-matrix
./gradlew build
```

The JAR will be created in `build/libs/`.

### Project Structure

```
qupath-extension-confusion-matrix/
├── src/main/java/qupath/ext/confusionmatrix/
│   ├── ConfusionMatrixExtension.java       # Extension entry point
│   ├── core/
│   │   ├── BootstrapAnalyzer.java          # Bootstrap confidence intervals
│   │   ├── ClassDiscovery.java             # Single-image class discovery
│   │   ├── MultiClassConfusionMatrix.java  # N x N matrix data structure
│   │   ├── OutlierDetector.java            # Statistical outlier detection
│   │   └── ProjectClassDiscovery.java      # Project-wide class discovery
│   ├── analysis/
│   │   ├── ImageAnalysisResult.java        # Per-image analysis result
│   │   ├── MultiClassAnalyzer.java         # Cell-to-point matching
│   │   └── ProjectAnalysisResult.java      # Aggregated project result
│   ├── export/
│   │   ├── CSVExporter.java                # Single-image CSV export
│   │   └── ProjectCSVExporter.java         # Project CSV export
│   ├── preferences/
│   │   └── CMPreferences.java              # Persistent settings
│   ├── probability/
│   │   ├── CalibrationBin.java             # Calibration analysis bin record
│   │   ├── ProbabilityCSVExporter.java     # Probability metrics CSV export
│   │   ├── ProbabilityExtractor.java       # Reflection-based probability extraction
│   │   ├── ProbabilityMetrics.java         # Log-loss, Brier, AUC-ROC, PR-AUC
│   │   ├── ProbabilityMetricsResult.java   # Metrics result container
│   │   ├── ProbabilityResult.java          # Per-object probability container
│   │   └── ProbabilityTabBuilder.java      # Probability Metrics tab UI
│   └── ui/
│       ├── ConfusionMatrixDialog.java      # Multi-tab dialog (Classification + Probability)
│       └── ProjectConfusionMatrixDialog.java  # Project analysis dialog
└── src/main/resources/
    └── qupath/ext/confusionmatrix/ui/strings.properties
```

---

## Authors

- **Michael Nelson** - [GitHub](https://github.com/MichaelSNelson)
- **Kristin Gallik**

## License

This project is licensed under the Apache License 2.0 - see the [LICENSE](LICENSE) file for details.

## Acknowledgments

- Built using patterns from the [QPSC project](https://github.com/MichaelSNelson/qupath-extension-qpsc)
- Inspired by the need for interactive classifier validation in multiplex imaging workflows
- Thanks to the QuPath community for their excellent documentation and examples

## AI-Assisted Development

This project was developed with assistance from [Claude](https://claude.ai) (Anthropic). Claude was used as a development tool for code generation, architecture design, debugging, and documentation throughout the project.

## Support

For general support and feature requests, please post on the [image.sc forum](https://forum.image.sc/) with the `#qupath` tag and mention `@Mike_Nelson` to flag the topic for my attention.

- **Bug reports**: [GitHub Issues](https://github.com/kgallik/QuPath_Confusion_Matrix_Extension/issues)
