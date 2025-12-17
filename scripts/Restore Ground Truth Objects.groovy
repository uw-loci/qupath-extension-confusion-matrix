//Set to false to restore test data for the entire project.
//True allows you to restore the data temporarily to the current image; you may then change images without saving or Reload to remove it quickly.
//Generally Run, not Run for Project, so that you can edit an individual image and then re-run "Store ground truth labels.groovy"
currentImageOnly = true

project=getProject()
current = getProjectEntry().getImageName()
project.getImageList().each{
    if (currentImageOnly && it.getImageName() == current){

        String imgName = it.getImageName()
        hierarchy = getCurrentHierarchy()

        createCurrentTrainingAreas(hierarchy, imgName)
        fireHierarchyUpdate()
        
    }else if(!currentImageOnly){
        //In case user does Run for project, warn them.
        print "CHANGES WILL NOT SHOW UP IN CURRENT IMAGE UNTIL YOU File->Reload data or change image"
        String imgName = it.getImageName()
        imageData = it.readImageData()
        hierarchy = imageData.getHierarchy()
        
        createTrainingAreas(hierarchy, imgName)
        it.saveImageData(imageData)
    }
}

print "Restored objects should have appeared for a single image. For a project, reload or change image as the saved data was modified."
def createTrainingAreas(hierarchy, imgName){
    def gson = GsonTools.getInstance(true);
    def type = new com.google.gson.reflect.TypeToken<List<qupath.lib.objects.PathObject>>() {}.getType();
    
    path = buildFilePath(PROJECT_BASE_DIR, 'testSetPoints')
    def json = new File(buildFilePath(PROJECT_BASE_DIR, 'testSetPoints', imgName + ".testarea"))
    deserializedAnnotations = gson.fromJson(json.getText('UTF-8'), type);
    hierarchy.addPathObjects(deserializedAnnotations)


    pointsFile= new File(buildFilePath(PROJECT_BASE_DIR, 'testSetPoints', imgName + ".testpts"))
    if (pointsFile.exists()){ 
        points = null
    
        pointsFile.withObjectInputStream {
            points = it.readObject()
        }
        hierarchy.addPathObjects(points)
    }
}
def createCurrentTrainingAreas(hierarchy, imgName){
    def gson = GsonTools.getInstance(true);
    def type = new com.google.gson.reflect.TypeToken<List<qupath.lib.objects.PathObject>>() {}.getType();
    
    path = buildFilePath(PROJECT_BASE_DIR, 'testSetPoints')
    def json = new File(buildFilePath(PROJECT_BASE_DIR, 'testSetPoints', imgName + ".testarea"))
    deserializedAnnotations = gson.fromJson(json.getText('UTF-8'), type);
    addObjects(deserializedAnnotations)


    pointsFile= new File(buildFilePath(PROJECT_BASE_DIR, 'testSetPoints', imgName + ".testpts"))
    points = null

    pointsFile.withObjectInputStream {
        points = it.readObject()
    }
    addObjects(points)


}
