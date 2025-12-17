import qupath.lib.objects.PathObjects
import qupath.lib.objects.PathObjectTools
import qupath.lib.roi.ROIs
import javafx.application.Platform
import javafx.stage.Stage
import javafx.scene.Scene
import javafx.scene.canvas.Canvas
import javafx.scene.canvas.GraphicsContext
import javafx.scene.layout.VBox
import javafx.scene.paint.Color
import javafx.scene.text.Font
import javafx.scene.text.FontWeight
import javafx.scene.text.TextAlignment
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Cursor
import javafx.scene.input.MouseEvent

// Get all cells and hierarchy
def imageData = getCurrentImageData()
def hierarchy = imageData.getHierarchy()
def cells = getCellObjects()
def pointAnnotations = getAnnotationObjects().findAll { it.getROI().isPoint() }

println "Processing ${cells.size()} cells with ${pointAnnotations.size()} point annotations..."
def startTime = System.currentTimeMillis()

// Extract all individual points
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

// Create a map to store labels for cells (using cell object as key)
def cellLabelMap = [:]

// For each point, use PathObjectTools spatial query to find overlapping cell
println "Finding cells for each point using PathObjectTools.getObjectsForLocation()..."
def labeledCount = 0

allPoints.eachWithIndex { point, pointIdx ->
    def pointX = point.x
    def pointY = point.y
    
    // Use PathObjectTools spatial query to get objects at this location
    // This uses QuPath's internal spatial indexing
    // Last parameter: -1 means search all ancestors
    def objectsAtPoint = PathObjectTools.getObjectsForLocation(
        hierarchy,
        pointX, 
        pointY, 
        0,     // z-position
        0,     // t-position
        -1     // maxAncestorDistance: -1 means all ancestors
    )
    
    // Filter for cell detections only
    def cellsAtPoint = objectsAtPoint.findAll { it.isCell() }
    
    if (!cellsAtPoint.isEmpty()) {
        // Get the label from this point
        def pointClass = point.pathClass
        def label = null
        
        if (pointClass != null) {
            if (pointClass.getName() == "YAP") {
                label = 1
            } else if (pointClass.getName().startsWith("Ignore")) {
                label = 0
            }
        }
        
        // Assign label to all cells at this point
        if (label != null) {
            cellsAtPoint.each { cell ->
                if (!cellLabelMap.containsKey(cell)) {
                    labeledCount++
                }
                cellLabelMap[cell] = label
            }
        }
    }
    
    // Progress indicator
    if ((pointIdx + 1) % 50 == 0 || pointIdx == allPoints.size() - 1) {
        def elapsed = System.currentTimeMillis() - startTime
        def rate = (pointIdx + 1) / (elapsed / 1000.0)
        println "Processed ${pointIdx + 1}/${allPoints.size()} points (${String.format('%.1f', rate)} points/sec, ${labeledCount} cells labeled)"
    }
}

println "Spatial query completed, now organizing results..."

// Now create the predictions and labels lists in the same order as cells
def predictions = []
def labels = []
def cellsList = []

cells.each { cell ->
    // Get prediction
    def pathClass = cell.getPathClass()
    def pred = (pathClass != null && pathClass.getName() == "YAP") ? 1 : 0
    predictions << pred
    
    // Get label from map (null if not labeled)
    def label = cellLabelMap[cell]
    labels << label
    
    cellsList << cell
}

def endTime = System.currentTimeMillis()
def totalTime = endTime - startTime
println "Total processing completed in ${totalTime} ms"
println "Found ${labeledCount} labeled cells"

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

// Helper function to get cells for a specific confusion matrix category
def getCellsForCategory(category, actualValues, predictedValues, cellsList) {
    def selectedCells = []
    
    actualValues.eachWithIndex { actual, i ->
        def predicted = predictedValues[i]
        def matches = false
        
        if (actual != null) {  // Only consider labeled cells
            switch(category) {
                case 'TP':
                    matches = (actual == 1 && predicted == 1)
                    break
                case 'TN':
                    matches = (actual == 0 && predicted == 0)
                    break
                case 'FP':
                    matches = (actual == 0 && predicted == 1)
                    break
                case 'FN':
                    matches = (actual == 1 && predicted == 0)
                    break
            }
        }
        
        if (matches) {
            selectedCells << cellsList[i]
        }
    }
    
    return selectedCells
}

// Helper function to draw the confusion matrix
def drawConfusionMatrix(GraphicsContext gc, matrix, metrics, totalCells, hoveredCell) {
    // Clear canvas
    gc.clearRect(0, 0, gc.getCanvas().getWidth(), gc.getCanvas().getHeight())
    gc.setFill(Color.WHITE)
    gc.fillRect(0, 0, gc.getCanvas().getWidth(), gc.getCanvas().getHeight())
    
    // Define cell size and positions
    double cellSize = 130
    double startX = 140
    double startY = 100
    
    // Draw title
    gc.setFont(Font.font("Arial", FontWeight.BOLD, 20))
    gc.setFill(Color.BLACK)
    gc.setTextAlign(TextAlignment.CENTER)
    gc.fillText("Confusion Matrix", 280, 35)
    
    // Draw "Predicted" label above matrix
    gc.setFont(Font.font("Arial", FontWeight.BOLD, 15))
    gc.fillText("Predicted", startX + cellSize, startY - 50)
    
    // Draw "Actual" label on left side (vertical)
    gc.save()
    gc.translate(startX - 80, startY + cellSize)
    gc.rotate(-90)
    gc.setTextAlign(TextAlignment.CENTER)
    gc.fillText("Actual", 0, 0)
    gc.restore()
    
    // Draw column headers (Negative, Positive)
    gc.setFont(Font.font("Arial", FontWeight.BOLD, 14))
    gc.setTextAlign(TextAlignment.CENTER)
    gc.fillText("Negative", startX + cellSize/2, startY - 20)
    gc.fillText("Positive", startX + cellSize + cellSize/2, startY - 20)
    
    // Draw row headers (Negative, Positive)
    gc.setTextAlign(TextAlignment.RIGHT)
    gc.fillText("Negative", startX - 15, startY + cellSize/2 + 5)
    gc.fillText("Positive", startX - 15, startY + cellSize + cellSize/2 + 5)
    
    // Reset text alignment
    gc.setTextAlign(TextAlignment.LEFT)
    
    // Get max value for color scaling
    def maxVal = [matrix.tp, matrix.tn, matrix.fp, matrix.fn].max()
    
    // Draw confusion matrix cells
    drawCell(gc, startX, startY, cellSize, matrix.tn, maxVal, "TN", hoveredCell == 'TN')
    drawCell(gc, startX + cellSize, startY, cellSize, matrix.fp, maxVal, "FP", hoveredCell == 'FP')
    drawCell(gc, startX, startY + cellSize, cellSize, matrix.fn, maxVal, "FN", hoveredCell == 'FN')
    drawCell(gc, startX + cellSize, startY + cellSize, cellSize, matrix.tp, maxVal, "TP", hoveredCell == 'TP')
    
    // Draw metrics below
    double metricsY = startY + 2 * cellSize + 60
    gc.setFont(Font.font("Arial", FontWeight.BOLD, 17))
    gc.setFill(Color.BLACK)
    gc.fillText("Performance Metrics", 165, metricsY)
    
    metricsY += 35
    gc.setFont(Font.font("Arial", FontWeight.NORMAL, 14))
    gc.fillText(String.format("Accuracy:    %.3f", metrics.accuracy), 140, metricsY)
    metricsY += 28
    gc.fillText(String.format("Precision:   %.3f", metrics.precision), 140, metricsY)
    metricsY += 28
    gc.fillText(String.format("Recall:      %.3f", metrics.recall), 140, metricsY)
    metricsY += 28
    gc.fillText(String.format("F1 Score:    %.3f", metrics.f1), 140, metricsY)
    metricsY += 28
    gc.fillText(String.format("Specificity: %.3f", metrics.specificity), 140, metricsY)
    
    metricsY += 45
    gc.setFont(Font.font("Arial", FontWeight.BOLD, 17))
    gc.fillText("Data Summary", 185, metricsY)
    metricsY += 30
    gc.setFont(Font.font("Arial", FontWeight.NORMAL, 14))
    gc.fillText("Labeled cells:   ${metrics.labeled}", 140, metricsY)
    metricsY += 28
    gc.fillText("Unlabeled cells: ${metrics.unlabeled}", 140, metricsY)
    metricsY += 28
    gc.fillText("Total cells:     ${totalCells}", 140, metricsY)
    metricsY += 28
    gc.fillText(String.format("Coverage:        %.1f%%", 100.0 * metrics.labeled / totalCells), 140, metricsY)
}

def drawCell(GraphicsContext gc, double x, double y, double size, int value, int maxVal, String label, boolean hovered) {
    // Calculate color intensity based on value
    double intensity = maxVal > 0 ? (double) value / maxVal : 0
    
    // Use blue-yellow color scale
    Color cellColor
    if (intensity > 0.5) {
        // More blue for higher values
        cellColor = Color.rgb(100, 100, 255)
    } else {
        // More yellow for lower values
        cellColor = Color.rgb(255, 255, 100)
    }
    
    // Add highlight effect if hovered
    if (hovered) {
        gc.setFill(Color.rgb(255, 200, 100))  // Orange highlight
    } else {
        gc.setFill(cellColor)
    }
    gc.fillRect(x, y, size, size)
    
    // Draw border (thicker if hovered)
    gc.setStroke(Color.BLACK)
    gc.setLineWidth(hovered ? 4 : 2)
    gc.strokeRect(x, y, size, size)
    
    // Draw value (centered)
    gc.setFont(Font.font("Arial", FontWeight.BOLD, 32))
    gc.setFill(Color.BLACK)
    gc.setTextAlign(TextAlignment.CENTER)
    String valueStr = String.valueOf(value)
    gc.fillText(valueStr, x + size/2, y + size/2 + 10)
    
    // Draw label (centered, near bottom)
    gc.setFont(Font.font("Arial", FontWeight.NORMAL, 14))
    gc.fillText(label, x + size/2, y + size - 20)
    
    // Reset alignment
    gc.setTextAlign(TextAlignment.LEFT)
}

// Helper to determine which cell is at mouse position
def getCellAtPosition(mouseX, mouseY, startX, startY, cellSize) {
    if (mouseX >= startX && mouseX < startX + cellSize) {
        if (mouseY >= startY && mouseY < startY + cellSize) {
            return 'TN'
        } else if (mouseY >= startY + cellSize && mouseY < startY + 2*cellSize) {
            return 'FN'
        }
    } else if (mouseX >= startX + cellSize && mouseX < startX + 2*cellSize) {
        if (mouseY >= startY && mouseY < startY + cellSize) {
            return 'FP'
        } else if (mouseY >= startY + cellSize && mouseY < startY + 2*cellSize) {
            return 'TP'
        }
    }
    return null
}

// Create and display the GUI using JavaFX
Platform.runLater {
    Stage stage = new Stage()
    stage.setTitle("Confusion Matrix - YAP Classification")
    
    // Create canvas for drawing
    Canvas canvas = new Canvas(560, 800)
    GraphicsContext gc = canvas.getGraphicsContext2D()
    
    // Variables for interaction
    def hoveredCell = null
    double cellSize = 130
    double startX = 140
    double startY = 100
    
    // Initial draw
    drawConfusionMatrix(gc, matrix, metrics, cells.size(), hoveredCell)
    
    // Add mouse hover effect
    canvas.setOnMouseMoved { MouseEvent event ->
        def newHovered = getCellAtPosition(event.getX(), event.getY(), startX, startY, cellSize)
        
        if (newHovered != hoveredCell) {
            hoveredCell = newHovered
            drawConfusionMatrix(gc, matrix, metrics, cells.size(), hoveredCell)
            
            // Change cursor when over a cell
            if (hoveredCell != null) {
                canvas.setCursor(Cursor.HAND)
            } else {
                canvas.setCursor(Cursor.DEFAULT)
            }
        }
    }
    
    // Add click handler to select cells
    canvas.setOnMouseClicked { MouseEvent event ->
        def clickedCell = getCellAtPosition(event.getX(), event.getY(), startX, startY, cellSize)
        
        if (clickedCell != null) {
            // Get cells for this category
            def selectedCells = getCellsForCategory(clickedCell, labels, predictions, cellsList)
            
            println "\n=== Clicked ${clickedCell} ==="
            println "Selecting ${selectedCells.size()} cells in QuPath"
            
            // Select cells in QuPath
            hierarchy.getSelectionModel().clearSelection()
            hierarchy.getSelectionModel().selectObjects(selectedCells)
            
            // Fire hierarchy change to update display
            hierarchy.fireHierarchyChangedEvent(hierarchy.getRootObject())
            
            println "Selected ${selectedCells.size()} ${clickedCell} cells"
        }
    }
    
    // Reset hover when mouse exits
    canvas.setOnMouseExited { MouseEvent event ->
        if (hoveredCell != null) {
            hoveredCell = null
            drawConfusionMatrix(gc, matrix, metrics, cells.size(), hoveredCell)
            canvas.setCursor(Cursor.DEFAULT)
        }
    }
    
    // Create layout
    VBox root = new VBox(10)
    root.setPadding(new Insets(10))
    root.setAlignment(Pos.CENTER)
    root.getChildren().add(canvas)
    
    // Create scene and show
    Scene scene = new Scene(root, 580, 820)
    stage.setScene(scene)
    stage.show()
}

println "\n=== Confusion Matrix GUI Opened ==="
println "Total cells: ${cells.size()}"
println "Labeled cells: ${metrics.labeled}"
println "Unlabeled cells: ${metrics.unlabeled}"
println "TP: ${matrix.tp}, TN: ${matrix.tn}, FP: ${matrix.fp}, FN: ${matrix.fn}"
println "\nClick on any matrix cell to select those cells in QuPath!"