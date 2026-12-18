import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.stage.Stage;
import javafx.stage.Window;

import qupath.ext.confusionmatrix.ui.ConfusionMatrixDialog;
import qupath.ext.confusionmatrix.ui.ProjectConfusionMatrixDialog;
import qupath.lib.gui.QuPathGUI;
import qupath.lib.images.ImageData;
import qupath.lib.images.servers.ImageServerProvider;
import qupath.lib.images.servers.WrappedBufferedImageServer;
import qupath.lib.objects.PathObject;
import qupath.lib.objects.PathObjects;
import qupath.lib.objects.classes.PathClass;
import qupath.lib.objects.hierarchy.PathObjectHierarchy;
import qupath.lib.projects.Project;
import qupath.lib.projects.Projects;
import qupath.lib.roi.ROIs;
import qupath.lib.roi.interfaces.ROI;

/**
 * Real-QuPath scenario for the two confusion matrix windows.
 *
 * <p>Part A, single image: class discovery and the analysis must not run on the JavaFX thread.
 * The ground-truth annotations of the open image record every call that the extension's
 * discovery or analysis code makes to them on that thread, while the window opens and for Refresh and Split
 * classes; the result is read back from the status line each time.
 *
 * <p>Part B, project: the image that is open in the viewer is scored from the viewer's data.
 * A cell is added to the open image without saving; the project window must count it, and the
 * threads that read the project must be daemon threads, so they cannot keep QuPath alive.
 *
 * <p>args: outputDir (created; a small project is written under it)
 */
public final class ConfusionMatrixThreadAndOpenImageScenario {

    private static int failures = 0;

    private static final List<String> FX_CALLS = Collections.synchronizedList(new ArrayList<>());

    /** Names of non-daemon threads seen running the extension's discovery or analysis code. */
    private static final java.util.Set<String> NON_DAEMON = Collections.synchronizedSet(new java.util.TreeSet<>());

    private static void check(boolean condition, String what) {
        System.out.println((condition ? "[PASS] " : "[FAIL] ") + what);
        if (!condition) failures++;
    }

    private static void note(String what) {
        System.out.println("[....] " + what);
    }

    /** A ROI that notes calls made by the extension's discovery or analysis code on the FX thread. */
    private static ROI recording(ROI roi) {
        return (ROI) Proxy.newProxyInstance(ROI.class.getClassLoader(), new Class<?>[] {ROI.class},
                (proxy, method, methodArgs) -> {
                    if (!Platform.isFxApplicationThread() && !Thread.currentThread().isDaemon()) {
                        for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
                            if (frame.getClassName().startsWith("qupath.ext.confusionmatrix.")) {
                                NON_DAEMON.add(Thread.currentThread().getName());
                                break;
                            }
                        }
                    }
                    if (Platform.isFxApplicationThread()) {
                        for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
                            String c = frame.getClassName();
                            if (c.startsWith("qupath.ext.confusionmatrix.core.")
                                    || c.startsWith("qupath.ext.confusionmatrix.analysis.")) {
                                FX_CALLS.add(c.substring(c.lastIndexOf('.') + 1) + "." + frame.getMethodName() + ":"
                                        + frame.getLineNumber());
                                break;
                            }
                        }
                    }
                    try {
                        return method.invoke(roi, methodArgs);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    private static PathObject cell(double x, double y, String pathClass) {
        return PathObjects.createCellObject(ROIs.createRectangleROI(x, y, 10, 10, null),
                ROIs.createRectangleROI(x + 3, y + 3, 4, 4, null), PathClass.fromString(pathClass), null);
    }

    /** Two ground-truth areas, five cells: Tumor area holds 2 Tumor + 1 Stroma, Stroma area holds 2 Stroma. */
    private static void fill(PathObjectHierarchy hierarchy, boolean record) {
        ROI tumor = ROIs.createRectangleROI(0, 0, 200, 200, null);
        ROI stroma = ROIs.createRectangleROI(300, 0, 200, 200, null);
        hierarchy.addObject(PathObjects.createAnnotationObject(
                record ? recording(tumor) : tumor, PathClass.fromString("Tumor")));
        hierarchy.addObject(PathObjects.createAnnotationObject(
                record ? recording(stroma) : stroma, PathClass.fromString("Stroma")));
        hierarchy.addObject(cell(20, 20, "Tumor"));
        hierarchy.addObject(cell(60, 20, "Tumor"));
        hierarchy.addObject(cell(100, 20, "Stroma"));
        hierarchy.addObject(cell(320, 20, "Stroma"));
        hierarchy.addObject(cell(360, 20, "Stroma"));
    }

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]);
        Files.createDirectories(out);
        startFx();
        QuPathGUI qupath = onFx(QuPathGUI::createHiddenInstance);

        // ---- Part A: single image ----
        var server = new WrappedBufferedImageServer("single.tif", new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB));
        var hierarchy = new PathObjectHierarchy();
        fill(hierarchy, true);
        ImageData<BufferedImage> single = new ImageData<>(server, hierarchy, ImageData.ImageType.BRIGHTFIELD_H_E);
        onFx(() -> {
            qupath.getViewer().setImageData(single);
            return null;
        });
        FX_CALLS.clear();
        onFx(() -> {
            ConfusionMatrixDialog.showDialog(qupath);
            return null;
        });
        String title = "Confusion Matrix - Multi-Class Analysis";
        check(waitFor(() -> status(title).contains("5 labeled cells")),
                "single image: analysis finished with 5 labeled cells (status: " + onFx(() -> status(title)) + ")");
        checkFxCalls("opening the single-image window");

        onFx(() -> {
            button(stage(title), "Refresh").fire();
            return null;
        });
        Thread.sleep(300);
        check(waitFor(() -> status(title).contains("5 labeled cells")), "single image: Refresh finished");
        checkFxCalls("Refresh");

        onFx(() -> {
            button(stage(title), "Split classes").fire();
            return null;
        });
        Thread.sleep(300);
        check(waitFor(() -> status(title).contains("markers")),
                "single image: Split classes finished (status: " + onFx(() -> status(title)) + ")");
        checkFxCalls("Split classes");
        onFx(() -> {
            stage(title).close();
            return null;
        });

        // ---- Part B: project, open image with an unsaved cell ----
        Path imagesDir = Files.createDirectories(out.resolve("images"));
        Path projectDir = Files.createDirectories(out.resolve("project"));
        Project<BufferedImage> project = Projects.createProject(projectDir.toFile(), BufferedImage.class);
        File f = imagesDir.resolve("p1.tif").toFile();
        ImageIO.write(new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB), "tif", f);
        var support = ImageServerProvider.getPreferredUriImageSupport(BufferedImage.class, f.getAbsolutePath());
        var entry = project.addImage(support.getBuilders().get(0));
        entry.setImageName("p1");
        ImageData<BufferedImage> saved = entry.readImageData();
        saved.setImageType(ImageData.ImageType.BRIGHTFIELD_H_E);
        fill(saved.getHierarchy(), false);
        entry.saveImageData(saved);
        saved.close();
        project.syncChanges();

        ImageData<BufferedImage> live = entry.readImageData();
        onFx(() -> {
            qupath.setProject(project);
            qupath.getViewer().setImageData(live);
            // Recording ground-truth annotations, so the threads that score this image are seen
            live.getHierarchy().clearAll();
            fill(live.getHierarchy(), true);
            live.getHierarchy().addObject(cell(140, 20, "Tumor"));
            return null;
        });
        NON_DAEMON.clear();
        check(entry.readHierarchy().getCellObjects().size() == 5 && live.getHierarchy().getCellObjects().size() == 6,
                "project image: 5 cells saved, 6 in the viewer (one unsaved)");
        onFx(() -> {
            ProjectConfusionMatrixDialog.showDialog(qupath);
            return null;
        });
        String projectTitle = onFx(() -> {
            for (Window w : Window.getWindows()) {
                if (w instanceof Stage s && s.isShowing() && s.getTitle() != null && s.getTitle().contains("Project")
                        && s.getTitle().contains("Confusion")) {
                    return s.getTitle();
                }
            }
            return null;
        });
        note("project window: " + projectTitle);
        check(projectTitle != null, "the project window opened");
        if (projectTitle != null) {
            boolean done = waitFor(() -> status(projectTitle).startsWith("Analysis complete"));
            String status = onFx(() -> status(projectTitle));
            check(done && status.contains("6 cells"),
                    "project: the open image is scored with its unsaved cell (status: " + status + ")");
            check(NON_DAEMON.isEmpty(), "project: discovery and analysis run on daemon threads"
                    + (NON_DAEMON.isEmpty() ? "" : " (non-daemon: " + NON_DAEMON + ")"));
            onFx(() -> {
                stage(projectTitle).close();
                return null;
            });
        }

        onFx(() -> {
            qupath.getViewer().setImageData(null);
            return null;
        });
        System.out.println();
        System.out.println(failures == 0 ? "SCENARIO PASSED" : "SCENARIO FAILED (" + failures + ")");
        Platform.exit();
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void checkFxCalls(String step) throws Exception {
        onFx(() -> null);
        List<String> calls;
        synchronized (FX_CALLS) {
            calls = new ArrayList<>(FX_CALLS);
            FX_CALLS.clear();
        }
        check(calls.isEmpty(), "no discovery or analysis on the JavaFX thread while " + step
                + (calls.isEmpty() ? "" : ": " + calls.size() + " ROI call(s), first " + calls.get(0)));
    }

    private static Stage stage(String title) {
        for (Window w : Window.getWindows()) {
            if (w instanceof Stage s && s.isShowing() && title.equals(s.getTitle())) return s;
        }
        throw new IllegalStateException("No window titled " + title);
    }

    private static void collect(Node node, List<Node> all) {
        all.add(node);
        if (node instanceof javafx.scene.control.TabPane tabs) {
            for (var tab : tabs.getTabs()) if (tab.getContent() != null) collect(tab.getContent(), all);
        }
        if (node instanceof javafx.scene.control.ScrollPane sp && sp.getContent() != null) collect(sp.getContent(), all);
        if (node instanceof javafx.scene.control.SplitPane split) {
            for (Node item : split.getItems()) collect(item, all);
        }
        if (node instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) collect(child, all);
        }
    }

    /** The status line: the label that reads Ready, Analyzing, Analysis complete, No ... */
    private static String status(String title) {
        List<Node> all = new ArrayList<>();
        collect(stage(title).getScene().getRoot(), all);
        String last = "";
        for (Node n : all) {
            if (n instanceof Label l && l.getText() != null) {
                String t = l.getText();
                if (t.startsWith("Analysis complete") || t.startsWith("Analyzing") || t.startsWith("Discovering")
                        || t.equals("Ready") || t.startsWith("No ") || t.contains("failed")) {
                    last = t;
                }
            }
        }
        return last;
    }

    private static ButtonBase button(Stage stage, String text) {
        List<Node> all = new ArrayList<>();
        collect(stage.getScene().getRoot(), all);
        for (Node n : all) {
            if (n instanceof ButtonBase b && n instanceof Labeled l && text.equals(l.getText())) return b;
        }
        throw new IllegalStateException("No button " + text);
    }

    private static boolean waitFor(Callable<Boolean> condition) throws Exception {
        long end = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < end) {
            if (onFx(condition)) return true;
            Thread.sleep(200);
        }
        return false;
    }

    private static void startFx() throws Exception {
        CountDownLatch up = new CountDownLatch(1);
        try {
            Platform.startup(up::countDown);
        } catch (IllegalStateException alreadyRunning) {
            up.countDown();
        }
        if (!up.await(60, TimeUnit.SECONDS)) {
            throw new IllegalStateException("JavaFX did not start");
        }
        Platform.setImplicitExit(false);
    }

    private static <T> T onFx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(180, TimeUnit.SECONDS);
    }
}
