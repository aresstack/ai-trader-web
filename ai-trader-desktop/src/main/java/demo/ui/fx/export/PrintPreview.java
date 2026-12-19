package demo.ui.fx.export;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.print.PageLayout;
import javafx.print.Printer;
import javafx.print.PrinterJob;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.effect.DropShadow;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.transform.Transform;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Print preview: the pages as they go to paper, then the system print dialog. The preview shows
 * snapshots rendered outside the themed window, so it looks the same in Metallic and Dark.
 * Pages are laid out again for the paper size and margins the user picks in the print dialog.
 */
public final class PrintPreview {
    private static final double PREVIEW_SCALE = 1.25;

    private PrintPreview() {
    }

    /** Show the preview for pages built by {@code pages}; nothing is printed without the user's confirmation. */
    public static void show(Window owner, String title, Function<PrintArea, List<Pane>> pages) {
        List<Pane> preview = pages.apply(defaultArea());
        Dialog<ButtonType> dialog = new Dialog<>();
        demo.ui.fx.ui.Dialogs.decorate(dialog);
        if (owner != null) dialog.initOwner(owner);
        dialog.setTitle("Druckvorschau – " + title);
        dialog.setResizable(true);
        VBox sheets = new VBox(16);
        sheets.setAlignment(Pos.TOP_CENTER);
        sheets.setPadding(new Insets(16));
        sheets.setStyle("-fx-background-color: #8a8f96;");
        for (WritableImage image : render(preview, PREVIEW_SCALE)) {
            ImageView view = new ImageView(image);
            view.setFitWidth(image.getWidth() / PREVIEW_SCALE);
            view.setPreserveRatio(true);
            view.setEffect(new DropShadow(8, Color.rgb(0, 0, 0, 0.45)));
            sheets.getChildren().add(view);
        }
        ScrollPane scroll = new ScrollPane(sheets);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportWidth(defaultArea().width() + 60);
        scroll.setPrefViewportHeight(Math.min(640, defaultArea().height() + 40));
        Label count = new Label(preview.size() == 1 ? "1 Seite" : preview.size() + " Seiten");
        VBox content = new VBox(6, count, scroll);
        content.setId("print-preview");
        dialog.getDialogPane().setContent(content);
        ButtonType print = new ButtonType("Drucken …", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(print, new ButtonType("Schließen", ButtonBar.ButtonData.CANCEL_CLOSE));
        dialog.showAndWait().filter(print::equals).ifPresent(ignored -> print(owner, pages));
    }

    /** Snapshots of the pages, each in a scene of its own without the application stylesheets. */
    public static List<WritableImage> render(List<Pane> pages, double scale) {
        List<WritableImage> images = new ArrayList<>();
        for (Pane page : pages) {
            Group root = new Group(page);
            new Scene(root, Color.WHITE);
            page.applyCss();
            page.layout();
            SnapshotParameters parameters = new SnapshotParameters();
            parameters.setFill(Color.WHITE);
            parameters.setTransform(Transform.scale(scale, scale));
            images.add(page.snapshot(parameters, null));
            root.getChildren().clear();
        }
        return images;
    }

    private static void print(Window owner, Function<PrintArea, List<Pane>> pages) {
        PrinterJob job = PrinterJob.createPrinterJob();
        if (job == null) {
            Alert alert = new Alert(Alert.AlertType.INFORMATION, "Es ist kein Drucker eingerichtet.");
            demo.ui.fx.ui.Dialogs.decorate(alert);
            alert.setTitle("Drucken");
            alert.setHeaderText(null);
            alert.showAndWait();
            return;
        }
        if (!job.showPrintDialog(owner)) {
            job.cancelJob();
            return;
        }
        PageLayout layout = job.getJobSettings().getPageLayout();
        boolean printed = true;
        for (Node page : pages.apply(PrintArea.of(layout))) {
            new Scene(new Group(page), Color.WHITE);
            if (!job.printPage(layout, page)) {
                printed = false;
                break;
            }
        }
        if (printed) job.endJob();
        else job.cancelJob();
    }

    private static PrintArea defaultArea() {
        try {
            Printer printer = Printer.getDefaultPrinter();
            return printer == null ? PrintArea.A4 : PrintArea.of(printer.getDefaultPageLayout());
        } catch (RuntimeException unavailable) {
            return PrintArea.A4;
        }
    }
}
