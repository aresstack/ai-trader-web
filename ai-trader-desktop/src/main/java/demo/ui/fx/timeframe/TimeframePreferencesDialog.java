package demo.ui.fx.timeframe;

import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.analysis.timeframe.TimeframePreferences;
import demo.ui.fx.ui.Dialogs;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Window;

/**
 * "Zeiträume und Farben": one row per timeframe with a switch and a colour, longest first,
 * plus a reset to the built-in ladder. OK applies to every open multi-timeframe panel and
 * persists; Abbrechen leaves everything as it was. The settings window offers the same on its page "Chart".
 */
public final class TimeframePreferencesDialog {
    private TimeframePreferencesDialog() {
    }

    public static void show(Window owner) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Zeiträume und Farben");
        if (owner != null) dialog.initOwner(owner);
        Dialogs.decorate(dialog);
        TimeframeChoice choice = new TimeframeChoice(TimeframeSettings.get().preferences());
        GridPane grid = new GridPane();
        grid.setId("timeframe-preferences");
        grid.setHgap(10);
        grid.setVgap(4);
        int row = 0;
        for (Timeframe timeframe : Timeframe.longestFirst()) {
            choice.enabled(timeframe).setMinWidth(56);
            Label description = new Label(timeframe.label() + " · " + TimeframeChoice.candles(timeframe));
            description.getStyleClass().add("caption");
            description.setMinWidth(180);
            grid.add(choice.enabled(timeframe), 0, row);
            grid.add(description, 1, row);
            grid.add(choice.colour(timeframe), 2, row);
            row++;
        }
        Label hint = new Label("Die Reihenfolge bleibt längster links, kürzester rechts. Abgeschaltete Zeiträume werden "
                + "nicht geladen und erscheinen weder im Chart noch in der Legende.");
        hint.setWrapText(true);
        hint.setMaxWidth(420);
        hint.getStyleClass().add("caption");
        Button reset = new Button("Standard wiederherstellen");
        reset.setId("timeframe-reset");
        reset.setOnAction(event -> choice.apply(TimeframePreferences.defaults()));
        HBox bottom = new HBox(reset);
        VBox content = new VBox(10, grid, hint, bottom);
        content.setPadding(new javafx.geometry.Insets(8, 12, 4, 12));
        dialog.getDialogPane().setContent(content);
        ButtonType ok = new ButtonType("Übernehmen", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(ok, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(ok).disableProperty().bind(choice.emptyProperty());
        dialog.showAndWait().filter(result -> result == ok).ifPresent(result ->
                TimeframeSettings.get().update(choice.over(TimeframeSettings.get().preferences())));
    }

    public static String hex(Color colour) {
        return String.format("#%02X%02X%02X", (int) Math.round(colour.getRed() * 255), (int) Math.round(colour.getGreen() * 255),
                (int) Math.round(colour.getBlue() * 255));
    }
}
