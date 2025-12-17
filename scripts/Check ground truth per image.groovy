/*
Purpose: Make it relatively easy to annotate ground truth cell classes, and check the ground truth against the classifier.

1. Create area Annotations with the class named in testClass.
2. Use Points annotations to identify cells of each class - this will require at least one Points object per class.
3. Store the Points and area Annotations to files in the "testSetPoints" subfolder of the project using "Store ground truth labels.groovy"
3b. If the above was successful, the Points and region annotations should disappear from the images.
The removal makes it easier to later use non-duplicated slides as validation slides - keeping extra objects from cluttering up results or future scripts.
4. Run check ground truth (or "per image" if you want individual image stats) in order to compare manual classifications to the classifier.
*/
/*
Recommended: Do not classify the cells in your training images before you create ground truth annotations. 
Store the labels first, then run the classifier, then run this script.
Use multiple images for the validation, do not validate on a single image! This script creates one confusion matrix/csv file per image.
Use the non-"per image" version to obtain an overall confusion matrix for your project.
*/
createCSV = true //Do you want to create a CSV file? If so, use true, otherwise false.
csvFileName = "_output.csv" //Saved directly to the project folder - image name precedes underscore
testClass = "Region*"  //This is the only class that the script will use to check for points validations.
//May allow extension of the script to support non-points validation annotations



project=getProject()
//First run through the project collects the total class list - both manually added objects and classifications.
//reasoning - some classes may be missing in any individual image
Set projectClassSet= gatherClassListFromProject(project).sort()
int s = projectClassSet.size()

//Number the classes and keep them in order ["tumor":0,"stroma":1...]
//Necessary for the confusion matrix at the end
def classMap = [:]
projectClassSet.eachWithIndex{t,i ->
    classMap[t] = i 
}

//print "ClassList size "+projectClassSet.size()
//THIS SHOULD NOT BE CHANGED TO FALSE UNLESS YOU ARE REALLY DIGGING INTO THE SCRIPT
WipeALLCurrentTestRegionsAndPoints = true

//Second runthrough will check the manual points objects against cell objects that contain them.
int missing = 0
project.getImageList().each{
    String imgName = it.getImageName()
    imageData = it.readImageData()
    hierarchy = imageData.getHierarchy()
    if(WipeALLCurrentTestRegionsAndPoints){
        wipeOut(hierarchy)
    }
    validationImage = createTrainingAreas(hierarchy, imgName)
    if (validationImage){
        //Create a results matrix to store whether each cell matches its training point
        int[][] results = new int[s][s]
        
        //create function here
        trainingAreas = hierarchy.getAnnotationObjects().findAll{it.getPathClass() == getPathClass(testClass)}
        //print trainingAreas
        //print "outside function object count"+ hierarchy.getDetectionObjects().findAll{it.isDetection() && it.getMeasurementList().containsNamedMeasurement("TestObject")}.size()
        //print "trainingArea count" + trainingAreas.size()
        Set childCells = []
        trainingAreas.each{a->
            roi = a.getROI()
            objects = hierarchy.getObjectsForROI(qupath.lib.objects.PathDetectionObject,roi).findAll{it.isCell()} //Remove findAll{} if objects not cells by QuPath definition
            //print objects.size()
            objects.each{c->
                childCells << c
            }
        }
        
        //WHY IS THIS VALUE WRONG
        //print imgName + " has " + childCells.size() + " cells in testing areas"
        //Cycle through cells within the training areas
        childCells.each{
            roi = it.getROI()
            temp = hierarchy.getObjectsForROI(qupath.lib.objects.PathDetectionObject,roi).find{it.getMeasurementList().containsNamedMeasurement("TestObject")}
            //print it.getPathClass()
    
            if(temp){
                int x = classMap[temp.getPathClass()]
                int y = classMap[it.getPathClass()]
                results[x][y] = results[x][y]+1
                if (x!=y){
                    it.getMeasurementList().putMeasurement("Misclassified", y)
                }else{it.getMeasurementList().putMeasurement("Misclassified", 0)}
                //print "value2 " + results[x][y]
            }else{missing++}
            //If there is no training point within a cell, add a counter to missing
        }
        wipeOut(hierarchy)
    
        it.saveImageData(imageData)
        //Cleanup and print
        print projectClassSet
        print "Confusion Matrix \n"
        row=0
        while(row<projectClassSet.size()){
        
            print results[row]
            row++
        }
        print "Cells in testing areas that do not have ground truths assigned: " +missing
        print " "
        print "Test counts - how well balanced is your testing data?"
        projectClassSet.eachWithIndex{c,x->
            print c as String +"   "+ results[x].sum()
            row++
        }
        
        path = buildFilePath(PROJECT_BASE_DIR, imgName+csvFileName)
        
        header = createHeader(projectClassSet)
        //print header
        new File(path).withWriter { fw ->
            fw.writeLine(header)
            results.eachWithIndex{l,x->
                String line = projectClassSet[x] as String +","+l.join(",")
                fw.writeLine(line)
            }
            fw.writeLine("Rows = Ground Truth, Example: row 2 col 1 is a cell of class Col 1 with a ground truth label of Row 2")
            fw.writeLine("Missing, groundtruth, points,"+missing as String)
        }
        print " "
        print "Output saved in project folder as " + imgName+csvFileName
    }
    
}


//Function takes the current project entry's hierarchy and name, and adds back in the training set.
def createTrainingAreas(hierarchy, imgName){

    def gson = GsonTools.getInstance(true);
    def type = new com.google.gson.reflect.TypeToken<List<qupath.lib.objects.PathObject>>() {}.getType();
    
    path = buildFilePath(PROJECT_BASE_DIR, 'testSetPoints')
    def json = new File(buildFilePath(PROJECT_BASE_DIR, 'testSetPoints', imgName + ".testarea"))
    if (json.exists()){
        deserializedAnnotations = gson.fromJson(json.getText('UTF-8'), type);
        hierarchy.addPathObjects(deserializedAnnotations)
    
        pointsFile= new File(buildFilePath(PROJECT_BASE_DIR, 'testSetPoints', imgName + ".testpts"))
        if (pointsFile.exists()){    
            points = null
            pointsFile.withObjectInputStream {
                trainingPoints = it.readObject()
            }
            //Convert Points annotations into individual detection objects
            trainingObjects = []
            trainingPoints.each{ 
                //Cycle through all points within a points object
                pathClass = it.getPathClass()
                it.getROI().getAllPoints().each{ 
                    //for each point, create a circle on top of it that is "size" pixels in diameter
                    x = it.getX()
                    y = it.getY()
                    size = 5
                    def roi = new EllipseROI(x-size/2,y-size/2,size,size, ImagePlane.getDefaultPlane())
                    
                    trainingObjects << PathObjects.createDetectionObject(roi, pathClass)
                    
                }
            }
            hierarchy.addPathObjects(trainingObjects)
    
            trainingObjects.each{
                it.getMeasurementList().putMeasurement("TestObject",1)
            }
            //hierarchy.removePathObjects(trainingPoints)
            
        }
        return true;
    } else {return false;}
}

def createHeader(Set projectClassSet){
    String header="Columns = Cell Classes,";
    projectClassSet.each{
        header = header+it as String+","
    }
    header = header.substring(0, header.length() - 1);
    return header;
}

def gatherClassListFromProject(project){
    Set projectClassSet = []
    project.getImageList().each{
        String imgName = it.getImageName()
        imageData = it.readImageData()
        hierarchy = imageData.getHierarchy()
        
        createTrainingAreas(hierarchy, imgName)
        projectClassSet = projectClassSet + hierarchy.getDetectionObjects().collect{it.getPathClass()} as Set
    }
    return projectClassSet
}
def wipeOut(hierarchy){
    hierarchy.removeObjects(hierarchy.getDetectionObjects().findAll{it.getMeasurementList().containsNamedMeasurement("TestObject")}, true)
    hierarchy.removeObjects(hierarchy.getAnnotationObjects().findAll{it.getROI().isPoint()},true)
    hierarchy.removeObjects(hierarchy.getAnnotationObjects().findAll{it.getPathClass() == getPathClass(testClass)},true)

}

import qupath.lib.regions.ImagePlane
import qupath.lib.roi.EllipseROI;
import qupath.lib.objects.PathDetectionObject