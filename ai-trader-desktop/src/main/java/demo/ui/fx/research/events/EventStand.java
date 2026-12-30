package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.application.events.SourceState;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

/**
 * How old the dates are, as one small sign: turning while a source is being read, a warning when one did not answer,
 * otherwise quiet. Which source delivered what and when is in its tooltip.
 */
final class EventStand extends StackPane {
    private final ProgressIndicator turning = new ProgressIndicator();
    private final StackPane sign = new StackPane();
    private final Tooltip tip = new Tooltip();
    private String icon = "";

    EventStand() {
        setId("events-stand");
        getStyleClass().add("event-stand");
        setAlignment(Pos.CENTER);
        setMinSize(Ui.CONTROL_HEIGHT, Ui.CONTROL_HEIGHT);
        setPrefSize(Ui.CONTROL_HEIGHT, Ui.CONTROL_HEIGHT);
        turning.setMaxSize(Ui.ICON_SIZE, Ui.ICON_SIZE);
        turning.setPrefSize(Ui.ICON_SIZE, Ui.ICON_SIZE);
        tip.setWrapText(true);
        tip.setMaxWidth(420);
        Tooltip.install(this, tip);
        getChildren().addAll(sign, turning);
    }

    void show(EventCalendar calendar, boolean busy) {
        List<SourceState> states = calendar.sourceStates();
        boolean warning = states.stream().anyMatch(SourceState::warning);
        turning.setVisible(busy);
        sign.setVisible(!busy);
        String wanted = warning ? Icons.ALERT : Icons.INFO;
        if (!wanted.equals(icon)) {
            icon = wanted;
            sign.getChildren().setAll(Icons.of(wanted, Ui.ICON_SIZE));
        }
        getStyleClass().remove("warning");
        if (warning) getStyleClass().add("warning");
        tip.setText(text(states, source -> calendar.ahead(source), busy, calendar.clock().instant()));
    }

    /**
     * "comdirect: 212 Termine ab heute, gelesen heute, 14:05 Uhr" and such a line for every other source, with the reason where one failed.
     *
     * @param ahead how many dates from today on a source names
     */
    static String text(List<SourceState> states, ToIntFunction<String> ahead, boolean busy, Instant now) {
        LocalDate today = now.atZone(GermanMoment.ZONE).toLocalDate();
        String lines = states.stream().map(state -> line(state, ahead.applyAsInt(state.name()), today)).collect(Collectors.joining("\n"));
        String head = busy ? "Termine werden gerade gelesen." : states.isEmpty() ? "Noch keine Termine gelesen." : "Woher die Termine kommen";
        return lines.isEmpty() ? head : head + "\n" + lines;
    }

    private static String line(SourceState state, int ahead, LocalDate today) {
        String stand = state.lastSuccess() == null ? "" : moment(state.lastSuccess(), today);
        String dates = ahead == 0 ? "keine Termine ab heute" : ahead == 1 ? "ein Termin ab heute" : ahead + " Termine ab heute";
        if (!state.warning()) return state.name() + ": " + dates + (stand.isEmpty() ? "" : ", gelesen " + stand);
        String reason = state.message().isBlank() ? "hat nicht geantwortet" : state.message().strip();
        String kept = ahead == 0 ? "" : (reason.endsWith(".") ? " " : ". ") + (ahead == 1 ? "Bekannt ist " : "Bekannt sind ") + dates + (stand.isEmpty() ? "" : ", gelesen " + stand) + ".";
        return state.name() + ": " + reason + kept;
    }

    private static String moment(Instant at, LocalDate today) {
        ZonedDateTime time = at.atZone(GermanMoment.ZONE);
        LocalDate day = time.toLocalDate();
        String name = day.equals(today) ? "heute" : day.equals(today.minusDays(1)) ? "gestern" : BriefingText.day(day, today);
        return name + ", " + GermanMoment.clock(time.toLocalTime()) + " Uhr";
    }
}
