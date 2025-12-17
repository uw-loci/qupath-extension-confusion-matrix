import qupath.lib.objects.PathObjects
import qupath.lib.roi.ROIs
import javafx.application.Platform
import javafx.stage.Stage
import javafx.scene.Scene
import javafx.scene.canvas.Canvas
import javafx.scene.canvas.GraphicsContext
import javafx.scene.layout.VBox
import javafx.scene.layout.HBox
import javafx.scene.control.Label
import javafx.scene.paint.Color
import javafx.scene.text.Font
import javafx.scene.text.FontWeight
import javafx.geometry.Insets
import javafx.geometry.Pos

// Get all cells and point annotations
def imageData = getCurrentImageData()
def hierarchy = imageData.getHierarchy()
def cells = getCellObjects()
def pointAnnotations = getAnnotationObjects().findAll { it.getROI().isPoint() }

// Extract all individual points from point annotations
def allPoints = []
pointAnnotations.each { annotation ->
    def roi = annotation.getROI()
    def pointsList = roi.getAllPoints()
    pointsList.each { point ->
        allPoints << [
            x: point.getX(),
            y: point.getY(),
            pathClass: annotation.getPathClass()
        ]
    }
}

println "Found ${allPoints.size()} individual point labels"

// Empty lists for predictions and labels
def predictions = []
def labels = []

// Loop through all cells
cells.each { cell ->
    def cellROI = cell.getROI()
    
    // Get prediction (0 or 1 based on PathClass)
    def pathClass = cell.getPathClass()
    def pred = (pathClass != null && pathClass.getName() == "YAP") ? 1 : 0
    predictions << pred
    
    // Check if cell contains any point (ground truth)
    def groundTruth = null  // default is unlabeled
    
    for (point in allPoints) {
        // Check if point is inside cell ROI
        if (cellROI.contains(point.x, point.y)) {
            def pointClass = point.pathClass
            
            if (pointClass != null) {
                if (pointClass.getName() == "YAP") {
                    groundTruth = 1
                } else if (pointClass.getName().startsWith("Ignore")) {
                    groundTruth = 0
                }
            }
            break  // Found a point in this cell, stop searching
        }
    }
    
    labels << groundTruth
}

// Calculate confusion matrix (only on labeled data)
def calculateConfusionMatrix(actualValues, predictedValues) {
    def tp = 0, tn = 0, fp = 0, fn = 0
    def unlabeled = 0
    
    actualValues.eachWithIndex { actual, i ->
        def predicted = predictedValues[i]
        
        if (actual == null) {
            unlabeled++
        } else if (actual == 1 && predicted == 1) {
            tp++
        } else if (actual == 0 && predicted == 0) {
            tn++
        } else if (actual == 0 && predicted == 1) {
            fp++
        } else if (actual == 1 && predicted == 0) {
            fn++
        }
    }
    
    return [tp: tp, tn: tn, fp: fp, fn: fn, unlabeled: unlabeled]
}

def calculateMetrics(matrix) {
    def labeled = matrix.tp + matrix.tn + matrix.fp + matrix.fn
    
    if (labeled == 0) {
        return null
    }
    
    def accuracy = (matrix.tp + matrix.tn) / labeled
    def precision = (matrix.tp + matrix.fp) > 0 ? matrix.tp / (matrix.tp + matrix.fp) : 0
    def recall = (matrix.tp + matrix.fn) > 0 ? matrix.tp / (matrix.tp + matrix.fn) : 0
    def f1 = (precision + recall) > 0 ? 2 * (precision * recall) / (precision + recall) : 0
    def specificity = (matrix.tn + matrix.fp) > 0 ? matrix.tn / (matrix.tn + matrix.fp) : 0
    
    return [
        accuracy: accuracy,
        precision: precision,
        recall: recall,
        f1: f1,
        specificity: specificity,
        labeled: labeled,
        unlabeled: matrix.unlabeled
    ]
}

// Calculate confusion matrix and metrics
def matrix = calculateConfusionMatrix(labels, predictions)
def metrics = calculateMetrics(matrix)

if (metrics == null) {
    println "ERROR: No labeled data available"
    return
}

// Helper function to draw the confusion matrix
def drawConfusionMatrix(GraphicsContext gc, matrix, metrics, totalCells) {
    // Clear canvas
    gc.clearRect(0, 0, gc.getCanvas().getWidth(), gc.getCanvas().getHeight())
    gc.setFill(Color.WHITE)
    gc.fillRect(0, 0, gc.getCanvas().getWidth(), gc.getCanvas().getHeight())
    
    // Define cell size and positions
    double cellSize = 120
    double startX = 120
    double startY = 80
    
    // Draw title
    gc.setFont(Font.font("Arial", FontWeight.BOLD, 18))
    gc.setFill(Color.BLACK)
    gc.fillText("Confusion Matrix", 150, 30)
    
    // Draw axis labels
    gc.setFont(Font.font("Arial", FontWeight.BOLD, 14))
    gc.fillText("Predicted", startX + cellSize - 20, startY - 40)
    
    // Vertical label (Actual)
    gc.save()
    gc.translate(startX - 70, startY + cellSize)
    gc.rotate(-90)
    gc.fillText("Actual", 0, 0)
    gc.restore()
    
    // Draw class labels
    gc.setFont(Font.font("Arial", FontWeight.NORMAL, 12))
    gc.fillText("Negative", startX + cellSize/2 - 5, startY - 10)
    gc.fillText("Positive", startX + cellSize + cellSize/2 - 5, startY - 10)
    gc.fillText("Negative", startX - 20, startY + cellSize/2 + 5)
    gc.fillText("Positive", startX - 20, startY + cellSize + cellSize/2 + 5)
    
    // Get max value for color scaling
    def maxVal = [matrix.tp, matrix.tn, matrix.fp, matrix.fn].max()
    
    // Draw confusion matrix cells
    drawCell(gc, startX, startY, cellSize, matrix.tn, maxVal, "TN")
    drawCell(gc, startX + cellSize, startY, cellSize, matrix.fp, maxVal, "FP")
    drawCell(gc, startX, startY + cellSize, cellSize, matrix.fn, maxVal, "FN")
    drawCell(gc, startX + cellSize, startY + cellSize, cellSize, matrix.tp, maxVal, "TP")
    
    // Draw metrics below
    double metricsY = startY + 2 * cellSize + 50
    gc.setFont(Font.font("Arial", FontWeight.BOLD, 16))
    gc.setFill(Color.BLACK)
    gc.fillText("Performance Metrics", 150, metricsY)
    
    metricsY += 30
    gc.setFont(Font.font("Arial", FontWeight.NORMAL, 13))
    gc.fillText(String.format("Accuracy:    %.3f", metrics.accuracy), 100, metricsY)
    metricsY += 25
    gc.fillText(String.format("Precision:   %.3f", metrics.precision), 100, metricsY)
    metricsY += 25
    gc.fillText(String.format("Recall:      %.3f", metrics.recall), 100, metricsY)
    metricsY += 25
    gc.fillText(String.format("F1 Score:    %.3f", metrics.f1), 100, metricsY)
    metricsY += 25
    gc.fillText(String.format("Specificity: %.3f", metrics.specificity), 100, metricsY)
    
    metricsY += 40
    gc.setFont(Font.font("Arial", FontWeight.BOLD, 13))
    gc.fillText("Data Summary", 150, metricsY)
    metricsY += 25
    gc.setFont(Font.font("Arial", FontWeight.NORMAL, 13))
    gc.fillText("Labeled cells:   ${metrics.labeled}", 100, metricsY)
    metricsY += 25
    gc.fillText("Unlabeled cells: ${metrics.unlabeled}", 100, metricsY)
    metricsY += 25
    gc.fillText("Total cells:     ${totalCells}", 100, metricsY)
    metricsY += 25
    gc.fillText(String.format("Coverage:        %.1f%%", 100.0 * metrics.labeled / totalCells), 100, metricsY)
}

def drawCell(GraphicsContext gc, double x, double y, double size, int value, int maxVal, String label) {
    // Calculate color intensity based on value
    double intensity = maxVal > 0 ? (double) value / maxVal : 0
    
    // Use blue color scale
    int blue = (int) (255 * intensity)
    int red = (int) (255 * (1 - intensity * 0.7))
    int green = (int) (255 * (1 - intensity * 0.7))
    
    // Draw cell background
    gc.setFill(Color.rgb(red, green, blue))
    gc.fillRect(x, y, size, size)
    
    // Draw border
    gc.setStroke(Color.BLACK)
    gc.setLineWidth(2)
    gc.strokeRect(x, y, size, size)
    
    // Draw value
    gc.setFont(Font.font("Arial", FontWeight.BOLD, 24))
    gc.setFill(Color.BLACK)
    String valueStr = String.valueOf(value)
    // Approximate text centering (JavaFX Canvas doesn't have FontMetrics)
    double textX = x + size/2 - 10
    double textY = y + size/2 + 8
    gc.fillText(valueStr, textX, textY)
    
    // Draw label
    gc.setFont(Font.font("Arial", FontWeight.NORMAL, 12))
    double labelX = x + size/2 - 10
    double labelY = y + size - 10
    gc.fillText(label, labelX, labelY)
}

// Create and display the GUI using JavaFX (runs on JavaFX Application thread)
Platform.runLater {
    Stage stage = new Stage()
    stage.setTitle("Confusion Matrix - YAP Classification")
    
    // Create canvas for drawing
    Canvas canvas = new Canvas(500, 600)
    GraphicsContext gc = canvas.getGraphicsContext2D()
    
    // Draw the confusion matrix
    drawConfusionMatrix(gc, matrix, metrics, cells.size())
    
    // Create layout
    VBox root = new VBox(10)
    root.setPadding(new Insets(10))
    root.setAlignment(Pos.CENTER)
    root.getChildren().add(canvas)
    
    // Create scene and show
    Scene scene = new Scene(root, 520, 620)
    stage.setScene(scene)
    stage.show()
}

println "Confusion matrix GUI opened!"
println "\n=== Summary ==="
println "Total cells: ${cells.size()}"
println "Labeled cells: ${metrics.labeled}"
println "Unlabeled cells: ${metrics.unlabeled}"
println "TP: ${matrix.tp}, TN: ${matrix.tn}, FP: ${matrix.fp}, FN: ${matrix.fn}"