package demo.ui.fx.timeframe;

import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.analysis.timeframe.TimeframePreferences;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.paint.Color;

import java.util.EnumMap;
import java.util.Map;

/**
 * A switch and a colour for every timeframe, as the settings window and the dialog of the charts offer them.
 * Nothing holds before the owner stores the result of {@link #over}.
 */
public final class TimeframeChoice {
    private final Map<Timeframe, CheckBox> switches = new EnumMap<>(Timeframe.class);
    private final Map<Timeframe, ColorPicker> colours = new EnumMap<>(Timeframe.class);
    private final ReadOnlyBooleanWrapper empty = new ReadOnlyBooleanWrapper(this, "empty", false);

    public TimeframeChoice(TimeframePreferences current) {
        for (Timeframe timeframe : Timeframe.longestFirst()) {
            CheckBox enabled = new CheckBox(timeframe.abbreviation());
            enabled.setId("timeframe-enabled-" + timeframe.name());
            enabled.selectedProperty().addListener((observable, before, selected) ->
                    empty.set(switches.values().stream().noneMatch(CheckBox::isSelected)));
            ColorPicker picker = new ColorPicker();
            picker.setId("timeframe-colour-" + timeframe.name());
            picker.getStyleClass().add("button");
            picker.setPrefWidth(110);
            picker.disableProperty().bind(enabled.selectedProperty().not());
            switches.put(timeframe, enabled);
            colours.put(timeframe, picker);
        }
        apply(current);
    }

    /** The switch of a timeframe, captioned with its abbreviation. */
    public CheckBox enabled(Timeframe timeframe) {
        return switches.get(timeframe);
    }

    public ColorPicker colour(Timeframe timeframe) {
        return colours.get(timeframe);
    }

    /** Whether every timeframe is switched off; such a choice shows nothing and is not worth storing. */
    public ReadOnlyBooleanProperty emptyProperty() {
        return empty.getReadOnlyProperty();
    }

    /** Shows other preferences, for example the built-in ones. */
    public void apply(TimeframePreferences preferences) {
        for (Timeframe timeframe : Timeframe.values()) {
            switches.get(timeframe).setSelected(preferences.enabled(timeframe));
            colours.get(timeframe).setValue(Color.web(preferences.colour(timeframe)));
        }
    }

    /** The given preferences with the timeframes and colours chosen here; the reference layers stay as they are. */
    public TimeframePreferences over(TimeframePreferences current) {
        TimeframePreferences result = current;
        for (Timeframe timeframe : Timeframe.values()) {
            result = result.withEnabled(timeframe, switches.get(timeframe).isSelected());
            result = result.withColour(timeframe, TimeframePreferencesDialog.hex(colours.get(timeframe).getValue()));
        }
        return result;
    }

    /** The candles a timeframe is drawn in, for example "Tageskerzen". */
    public static String candles(Timeframe timeframe) {
        return switch (timeframe.period()) {
            case ONE_MINUTE -> "Minutenkerzen";
            case FIFTEEN_MINUTES -> "15-Minuten-Kerzen";
            case ONE_HOUR -> "Stundenkerzen";
            case ONE_DAY -> "Tageskerzen";
            default -> timeframe.period().toString();
        };
    }
}
