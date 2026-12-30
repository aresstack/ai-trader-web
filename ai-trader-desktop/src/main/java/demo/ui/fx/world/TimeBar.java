package demo.ui.fx.world;

import demo.ui.fx.present.AdvisorMay;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Slider;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.util.StringConverter;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The one clock of the window, below the globe: which moment it shows. At "jetzt" it follows the running clock; away
 * from it it holds one moment and does not creep on.
 */
final class TimeBar extends HBox {
    /** How far the timeline reaches back and ahead, in days. */
    static final int DAYS_BACK = 30, DAYS_AHEAD = 14;
    /** Narrower than this the dates below the line would run into each other. */
    private static final double ROOM_FOR_DATES = 330;

    private final Clock clock;
    private final Slider line = new Slider(-DAYS_BACK, DAYS_AHEAD, 0);
    private final Button now = new Button("Jetzt");
    /** The moment the line was set to; null while the window follows the clock. */
    private Instant fixed;

    /** @param moved called with every step of the line */
    TimeBar(Clock clock, ZoneId zone, Runnable moved) {
        super(8);
        this.clock = clock;
        line.setFocusTraversable(false);
        line.setMajorTickUnit(7);
        line.setMinorTickCount(6);
        line.setShowTickMarks(true);
        line.setShowTickLabels(true);
        line.setBlockIncrement(1);
        line.setMinWidth(40);
        line.setLabelFormatter(new StringConverter<>() {
            private final DateTimeFormatter day = DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMANY);

            @Override public String toString(Double days) {
                return Math.abs(days) < 0.5 ? "jetzt" : day.format(LocalDate.now(clock.withZone(zone)).plusDays(Math.round(days)));
            }

            @Override public Double fromString(String text) {
                return 0.0;
            }
        });
        line.setTooltip(new Tooltip("Zeitpunkt, den die Weltlage zeigt: " + DAYS_BACK + " Tage zurück bis " + DAYS_AHEAD + " Tage voraus"));
        line.setAccessibleText("Zeitpunkt in Tagen ab heute");
        line.valueProperty().addListener((observable, before, after) -> {
            fixed = live() ? null : clock.instant().plusSeconds(Math.round(line.getValue() * 86_400));
            now.setDisable(live());
            moved.run();
        });
        HBox.setHgrow(line, Priority.ALWAYS);
        line.setMaxWidth(Double.MAX_VALUE);
        Button back = step("◀", "Einen Tag zurück", -1);
        Button ahead = step("▶", "Einen Tag voraus", 1);
        now.setFocusTraversable(false);
        now.setDisable(true);
        now.setMinWidth(USE_PREF_SIZE);
        now.setTooltip(new Tooltip("Zurück zur laufenden Uhr"));
        AdvisorMay.press(now).setOnAction(event -> line.setValue(0));
        getChildren().addAll(back, line, ahead, now);
        setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add("world-bar");
        setMinWidth(0);
        widthProperty().addListener((observable, before, width) -> {
            boolean dates = width.doubleValue() >= ROOM_FOR_DATES;
            if (line.isShowTickLabels() != dates) line.setShowTickLabels(dates);
        });
    }

    private Button step(String text, String hint, int days) {
        Button button = new Button(text);
        button.setFocusTraversable(false);
        button.setMinWidth(USE_PREF_SIZE);
        button.setTooltip(new Tooltip(hint));
        AdvisorMay.press(button).setOnAction(event -> showDay(Math.round(line.getValue()) + days));
        return button;
    }

    /** True while the window follows the running clock. */
    boolean live() {
        return Math.abs(line.getValue()) < 1.0 / 48;
    }

    boolean future() {
        return moment().isAfter(clock.instant().plusSeconds(3600));
    }

    /** The moment the whole window shows. */
    Instant moment() {
        return fixed == null ? clock.instant() : fixed;
    }

    /** @param days from now, as the line holds it */
    void showDay(double days) {
        line.setValue(Math.max(-DAYS_BACK, Math.min(DAYS_AHEAD, days)));
    }
}
