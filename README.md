# QuPath Extension: Confusion Matrix

Compares the classes a QuPath object classifier gave your cells with classes you assigned by hand, and reports a confusion matrix and accuracy metrics for one image or a whole project.

## What it does

You mark a sample of cells with their correct class, using point annotations or classified area annotations. The extension pairs each marked cell with the class your classifier gave it and shows:

- an N x N confusion matrix (rows: your classes, columns: the classifier's). Click a square to select those cells in the viewer.
- per-class precision, recall and F1, and overall accuracy, balanced accuracy, Cohen's kappa, the Matthews correlation coefficient (MCC) and macro averages;
- optional bootstrap 95% confidence intervals for the overall metrics, resampling whole images or cells in a project;
- for a project, the summed matrix, each image's own matrix, and a flag on images whose accuracy or F1 is well below the others, with the reason;
- with **Split classes** ticked, each part of a composite class (such as FoxP3 in `Macrophage: FoxP3`) scored as its own positive/negative marker;
- for OpenCV object classifiers that report class probabilities, log-loss, Brier score, ROC and precision-recall areas and calibration tables ([Probability metrics](docs/PROBABILITY_METRICS.md)).

Every result can be exported to CSV.

![Confusion Matrix window: class checkboxes and warnings on the left, a color-coded matrix with cell counts in the center, overall and per-class metrics on the right](docs/images/multi-class-confusion-matrix.png)

## How ground truth is matched to cells

1. Each point annotation labels the cell it falls inside. A point outside every cell is ignored. Locked or not, every point counts.
2. Each unlocked, classified area annotation labels every still-unlabeled cell whose centroid lies inside it. A cell labeled by a point keeps that label. Lock an area to keep it out of the ground truth.
3. Cells without ground truth are left out of every metric.
4. A labeled cell whose predicted class is not one of the selected classes gets its own column; unclassified cells appear as **None**. These cells count as errors.

Annotation classes must use the same names as the classifier's classes. By default only cell objects are scored; tick **All Detections** to score other detections.

## Methods

| Output | How it is computed |
|---|---|
| Precision, recall, F1 per class | TP/(TP+FP), TP/(TP+FN), and their harmonic mean (Sokolova and Lapalme 2009). A zero denominator gives 0. |
| Specificity per class | TN/(TN+FP). In the CSV only. |
| Macro averages | Unweighted mean of the per-class values over classes that have ground truth. |
| Balanced accuracy | Mean per-class recall over classes that have ground truth. |
| Overall accuracy | Correct cells / labeled cells. |
| Cohen's kappa | Agreement corrected for chance (Cohen 1960). The tooltip's bands are from Landis and Koch (1977). |
| MCC | The multi-class form of the Matthews correlation coefficient (Gorodkin 2004). |
| Confidence intervals | Percentile bootstrap (Efron 1979), 1000 resamples by default, fixed random seed, 95% level. A project resamples whole images by default: each resample draws the images with replacement and sums their matrices, so the interval includes how much images differ (Field and Welsh 2007). It needs at least 3 images and is rough below 10. **Resample: Cells**, and the single-image window, draw labeled cells as if independent. Overall metrics only; per-class values have no interval. |
| Project result | The per-image matrices are summed and the metrics computed once on the sum. |
| Image outliers | Per-image accuracy and macro metrics (accuracy and F1 by default). An image is flagged when its value is more than 1.5, 2 (default) or 3 standard deviations below the mean of the images, or below Q1 - 1.5 x IQR, **and** at least the minimum gap below the mean (0.05 by default). Needs at least 3 images. |
| Markers (**Split classes**) | Each selected component is scored on every labeled cell as positive or negative, giving one 2 x 2 matrix per marker; a component missing from a class counts as negative. A ground-truth `Macrophage` on a cell predicted `Macrophage: FoxP3` is a FoxP3 false positive. |

The choice of metrics follows Metrics Reloaded (Maier-Hein et al. 2024).

## Before you trust the numbers

- Cells used to train the classifier inflate every metric. Score it on cells it was not trained on.
- With **Resample: Cells**, cells are treated as independent and the interval leaves out image-to-image variation. Keep the default, **Images**, for a project result.
- Each outlier flag states the image's value, how far it is below the mean, the range of the images and the rule. Change the minimum gap under **Outlier Detection**, or next to the flags in the **Per-Image Summary**.
- The single-image window warns when a class has fewer than 30 labeled cells, or the largest class is more than twice the smallest. Overall accuracy then mostly reflects the large classes; use balanced accuracy, MCC or the per-class values.
- **Analyze Project...** reads saved data, so save each image first.
- With **Split classes** ticked, a marker that is not part of a ground-truth class counts as negative. Annotate marker status on every ground-truth cell, or the misses count as false positives.

## Getting started

<details>
<summary><b>Installation</b></summary>

From the catalog (preferred):

1. In QuPath, open `Extensions > Manage extensions`.
2. Click `Manage extension catalogs > Add catalog` and add `https://github.com/uw-loci/qupath-catalog-mikenelson`.
3. Find **Confusion Matrix** in the list, install it, and restart QuPath.

Manual install:

1. Download the `-all.jar` file from the [Releases page](https://github.com/uw-loci/qupath-extension-confusion-matrix/releases).
2. Drag it onto the QuPath window, accept the copy to the extensions folder, and restart QuPath.

Requires QuPath 0.7.0 or later.

</details>

<details>
<summary><b>Single image</b></summary>

1. Detect cells and classify them with your object classifier.
2. Mark ground truth: click inside cells with the Points tool and set each points annotation's class, or draw areas and set their class.
3. Open `Extensions > Confusion Matrix > Analyze Confusion Matrix`. The window *Confusion Matrix - Multi-Class Analysis* opens, and the status line reports the number of classes and labeled cells.
4. Untick classes on the left to leave them out. Click a square of the matrix to select its cells in the viewer.
   With **Split classes** ticked, the list holds markers; pick the marker to show in **Marker** above the matrix. The **Markers** table under the matrix lists every marker.
5. The bottom bar holds **Split classes**, **All Detections**, **Verbose** (extra log output), **Bootstrap CIs**, **Refresh**, **Export CSV...** and **Close**.

</details>

<details>
<summary><b>Whole project</b></summary>

1. Prepare and save every image as above.
2. Open `Extensions > Confusion Matrix > Analyze Project...`. The window *Project Confusion Matrix Analysis* opens.
3. On the left, choose the images, the outlier method, the metrics to flag outliers on, and the classes.
4. **View Mode** switches between the summed matrix and one image's matrix; with **Split classes** ticked, **Marker** picks the marker. The **Per-Image Summary** lists each image's accuracy, macro F1 and number of labeled cells, and explains each flagged image.
5. **Bootstrap CIs** with **Resample** set to **Images** (default) or **Cells** adds intervals to the summed result.
6. Click a square to select its cells in the image that is open; right-click it to see how many cells each image contributed.

</details>

<details>
<summary><b>CSV contents</b></summary>

**Export CSV...** writes the confusion matrix (rows = ground truth, columns = prediction), the per-class metrics including specificity, the overall metrics, and a data summary. The project export adds a per-image summary and each image's confusion matrix.

With **Bootstrap CIs** ticked, a bootstrap section is added with the columns `Metric, Value, Bootstrap Median, Lower CI, Upper CI, Std Error`, and a header line naming what was resampled (cells or images) and how many. `Value` is the measured metric, the number the window shows; `Std Error` is the standard deviation of the bootstrap values.

With **Split classes** ticked, the export has one row per marker: `Marker, TP, FN, FP, TN, Sensitivity, Specificity, Precision, F1, Accuracy`, with NaN where a value is undefined. A project export gives each marker's summed counts.

</details>

<details>
<summary><b>Build from source</b></summary>

```bash
./gradlew shadowJar
```

The jar is written to `build/libs/`.

</details>

## References

- Bankhead P, et al. (2017). QuPath: Open source software for digital pathology image analysis. *Scientific Reports* 7:16878. [doi:10.1038/s41598-017-17204-5](https://doi.org/10.1038/s41598-017-17204-5)
- Sokolova M, Lapalme G (2009). A systematic analysis of performance measures for classification tasks. *Information Processing & Management* 45:427-437. [doi:10.1016/j.ipm.2009.03.002](https://doi.org/10.1016/j.ipm.2009.03.002)
- Cohen J (1960). A coefficient of agreement for nominal scales. *Educational and Psychological Measurement* 20:37-46. [doi:10.1177/001316446002000104](https://doi.org/10.1177/001316446002000104)
- Landis JR, Koch GG (1977). The measurement of observer agreement for categorical data. *Biometrics* 33:159-174. [doi:10.2307/2529310](https://doi.org/10.2307/2529310)
- Gorodkin J (2004). Comparing two K-category assignments by a K-category correlation coefficient. *Computational Biology and Chemistry* 28:367-374. [doi:10.1016/j.compbiolchem.2004.09.006](https://doi.org/10.1016/j.compbiolchem.2004.09.006)
- Efron B (1979). Bootstrap methods: another look at the jackknife. *Annals of Statistics* 7:1-26. [doi:10.1214/aos/1176344552](https://doi.org/10.1214/aos/1176344552)
- Field CA, Welsh AH (2007). Bootstrapping clustered data. *Journal of the Royal Statistical Society Series B* 69:369-390. [doi:10.1111/j.1467-9868.2007.00593.x](https://doi.org/10.1111/j.1467-9868.2007.00593.x)
- Maier-Hein L, et al. (2024). Metrics reloaded: recommendations for image analysis validation. *Nature Methods* 21:195-212. [doi:10.1038/s41592-023-02151-z](https://doi.org/10.1038/s41592-023-02151-z)

To cite this extension, give the repository URL and the version you used, and cite QuPath (Bankhead et al. 2017).

## Authors

- **Michael Nelson** - [GitHub](https://github.com/MichaelSNelson)
- **Kristin Gallik** - [GitHub](https://github.com/kgallik)

Kristin Gallik and Michael Nelson started this extension in Kristin Gallik's repository, which holds the releases up to v0.2.2. Development continues here with the full commit history.

## License

Apache License 2.0; see [LICENSE](LICENSE).

## AI-assisted development

This project was developed with assistance from [Claude](https://claude.ai) (Anthropic), used for code generation, debugging and documentation.

## Support

Post questions and feature requests on the [image.sc forum](https://forum.image.sc/) with the `#qupath` tag and mention `@Mike_Nelson`. Report bugs in [GitHub Issues](https://github.com/uw-loci/qupath-extension-confusion-matrix/issues).
