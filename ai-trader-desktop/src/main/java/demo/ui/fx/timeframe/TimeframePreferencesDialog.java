package demo.ui.fx.timeframe;

import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.analysis.timeframe.TimeframePreferences;
import demo.ui.fx.ui.Dialogs;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Window;

import java.util.EnumMap;
import java.util.Map;

/**
 * "Zeiträume und Farben": one row per timeframe with a switch and a colour, longest first,
 * plus a reset to the built-in ladder. OK applies to every open multi-timeframe panel and
 * persists; Abbrechen leaves everything as it was.
 */
public final class TimeframePreferencesDialog {
    private final Map<Timeframe, CheckBox> switches = new EnumMap<>(Timeframe.class);
    private final Map<Timeframe, ColorPicker> colours = new EnumMap<>(Timeframe.class);

    private TimeframePreferencesDialog() {
    }

    public static void show(Window owner) {
        new TimeframePreferencesDialog().open(owner);
    }

    private void open(Window owner) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Zeiträume und Farben");
        if (owner != null) dialog.initOwner(owner);
        Dialogs.decorate(dialog);
        TimeframePreferences current = TimeframeSettings.get().preferences();
        GridPane grid = new GridPane();
        grid.setId("timeframe-preferences");
        grid.setHgap(10);
        grid.setVgap(4);
        int row = 0;
        for (Timeframe timeframe : Timeframe.longestFirst()) {
            CheckBox enabled = new CheckBox(timeframe.abbreviation());
            enabled.setId("timeframe-enabled-" + timeframe.name());
            enabled.setSelected(current.enabled(timeframe));
            enabled.setMinWidth(56);
            Label description = new Label(timeframe.label() + " · " + period(timeframe));
            description.getStyleClass().add("caption");
            description.setMinWidth(180);
            ColorPicker picker = new ColorPicker(Color.web(current.colour(timeframe)));
            picker.setId("timeframe-colour-" + timeframe.name());
            picker.getStyleClass().add("button");
            picker.setPrefWidth(110);
            picker.disableProperty().bind(enabled.selectedProperty().not());
            switches.put(timeframe, enabled);
            colours.put(timeframe, picker);
            grid.add(enabled, 0, row);
            grid.add(description, 1, row);
            grid.add(picker, 2, row);
            row++;
        }
        Label hint = new Label("Die Reihenfolge bleibt längster links, kürzester rechts. Abgeschaltete Zeiträume werden "
                + "nicht geladen und erscheinen weder im Chart noch in der Legende.");
        hint.setWrapText(true);
        hint.setMaxWidth(420);
        hint.getStyleClass().add("caption");
        Button reset = new Button("Standard wiederherstellen");
        reset.setId("timeframe-reset");
        reset.setOnAction(event -> apply(TimeframePreferences.defaults()));
        HBox bottom = new HBox(reset);
        VBox content = new VBox(10, grid, hint, bottom);
        content.setPadding(new javafx.geometry.Insets(8, 12, 4, 12));
        dialog.getDialogPane().setContent(content);
        ButtonType ok = new ButtonType("Übernehmen", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(ok, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(ok).disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(
                () -> switches.values().stream().noneMatch(CheckBox::isSelected),
                switches.values().stream().map(CheckBox::selectedProperty).toArray(javafx.beans.Observable[]::new)));
        dialog.showAndWait().filter(result -> result == ok).ifPresent(result -> TimeframeSettings.get().update(collect()));
    }

    private static String period(Timeframe timeframe) {
        return switch (timeframe.period()) {
            case ONE_MINUTE -> "Minutenkerzen";
            case FIFTEEN_MINUTES -> "15-Minuten-Kerzen";
            case ONE_HOUR -> "Stundenkerzen";
            case ONE_DAY -> "Tageskerzen";
            default -> timeframe.period().toString();
        };
    }

    /** Put a preference set into the controls, e.g. the defaults. */
    private void apply(TimeframePreferences preferences) {
        for (Timeframe timeframe : Timeframe.values()) {
            switches.get(timeframe).setSelected(preferences.enabled(timeframe));
            colours.get(timeframe).setValue(Color.web(preferences.colour(timeframe)));
        }
    }

    private TimeframePreferences collect() {
        TimeframePreferences result = TimeframePreferences.defaults();
        for (Timeframe timeframe : Timeframe.values()) {
            result = result.withEnabled(timeframe, switches.get(timeframe).isSelected());
            result = result.withColour(timeframe, hex(colours.get(timeframe).getValue()));
        }
        return result;
    }

    public static String hex(Color colour) {
        return String.format("#%02X%02X%02X", (int) Math.round(colour.getRed() * 255), (int) Math.round(colour.getGreen() * 255),
                (int) Math.round(colour.getBlue() * 255));
    }
}
