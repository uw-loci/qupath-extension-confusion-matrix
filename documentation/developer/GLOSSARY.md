# Confusion Matrix developer glossary

One name per concept in new code, comments and docs. The project-wide rules are in
`agents/extension-team/shared/NAMING_AND_CONCEPTS.md` (QPSC monorepo); this file adds the terms
specific to this extension and lists the names that must not change. Everything below was read
from the code; when the code changes, change this file in the same commit.

## Terms

| Concept | Use | Where |
|---|---|---|
| Ground truth | the annotations a cell's class is scored against: point annotations, and unlocked area annotations that have a class | `core/ClassDiscovery` |
| Matching class | a class found both on cells and on ground-truth annotations; only these are offered for scoring | `ClassDiscovery.getMatchingClassList` |
| Cell-only / ground-truth-only class | a class found on one side only; shown as a warning, never scored | `ClassDiscovery` |
| None class | the pooled class `None` for unclassified and `Ignore*` objects | `ClassDiscovery.NONE_CLASS` |
| Marker mode | Split classes ticked: each component of a composite class is scored as its own positive/negative call | `analysis/MarkerAnalyzer`, `ui/MarkerSummary` |
| Analysis result | one image's matrix (`ImageAnalysisResult`); the project aggregate is `ProjectAnalysisResult` | `analysis/` |
| Bootstrap | resampling of labeled cells for confidence intervals; cells are treated as independent | `core/BootstrapAnalyzer` |
| Outlier | an image flagged by the z-score or IQR test on a metric, and at least the minimum gap below the mean of the images | `core/OutlierDetector` |
| Open image | an image open in a viewer is scored from the viewer's data, not from its saved data | `ProjectConfusionMatrixDialog.openImages` |

## Look-alikes that stay separate

| Pair | Difference |
|---|---|
| class / marker | a class is the full `PathClass` name (`Macrophage: FoxP3`); a marker is one component of it (`FoxP3`) |
| actual / predicted | actual = the ground-truth annotation's class (matrix rows); predicted = the cell's class (columns) |
| single-image window / project window | `ConfusionMatrixDialog` holds the image data it was opened with; `ProjectConfusionMatrixDialog` reads every selected project image on each run |

## Never change

Contracts with saved preferences, exported files that users already parse, and saved window
positions. Add to them; do not rename or remove.

- **Preference keys**, all in `preferences/ConfusionMatrixPreferences` with the prefix
  `confusionmatrix.`: `positiveClass`, `negativePrefix`, `showNormalized`,
  `applyToAllDetections`, `dialogWidth`, `dialogHeight`, `bootstrapIterations`,
  `bootstrapConfidence`, `outlierMinGap`.
- **Class-name conventions read from a user's project**: the prefix `Ignore`
  (`ClassDiscovery.IGNORE_PREFIX`), the pooled class name `None` (`ClassDiscovery.NONE_CLASS`),
  and the marker-mode class names `<marker>+` and `<marker>-` (`MarkerAnalyzer.positive`,
  `MarkerAnalyzer.negative`), which appear in the exported CSV.
- **CSV layout** written by `export/CSVExporter`, `export/ProjectCSVExporter` and
  `probability/ProbabilityCSVExporter`: the `#` header lines, the section markers
  (`## CONFUSION MATRIX`, `## PER-CLASS METRICS`, `## OVERALL METRICS`,
  `## BOOTSTRAP CONFIDENCE INTERVALS`) and the column headers
  (`Actual\Predicted`, `Row Total`, `Column Total`,
  `Class,Precision,Recall,Specificity,F1 Score,Support (Actual Count)`, `Metric,Value`).
- **Window titles** `Confusion Matrix - Multi-Class Analysis` and
  `Project Confusion Matrix Analysis`: saved window positions are keyed on the title.
- **The scripts in `scripts/`** are user-facing examples; the class names and measurement names
  they read are the user's own.

There is no scripting API class, and the extension writes nothing to the image or the project
(a click on the matrix only changes the selection).
