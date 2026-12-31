package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.today.DayPhase;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.today.TodayText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.alerts.Alert;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** The alarms that have gone off, and those that are closest to it. */
public final class AlertsCard implements TodayCard {
    public static final String KEY = "alerts";
    private static final int MOST = 5;

    private final Supplier<Optional<List<AlertView>>> alerts;

    /** @param alerts every alarm, fresh ones first, then the nearest; empty while the program has no such service */
    public AlertsCard(Supplier<Optional<List<AlertView>>> alerts) {
        this.alerts = Objects.requireNonNull(alerts, "alerts");
    }

    @Override public String key() { return KEY; }
    @Override public String title() { return "Alarme"; }
    @Override public String meaning() { return "Was ausgelöst wurde und was am nächsten dran ist."; }
    @Override public TodayTarget target() { return TodayTarget.window(PanelKind.ALERTS); }
    @Override public Duration every(DayPhase phase) { return Duration.ofSeconds(5); }

    @Override public int rank(DayPhase phase) {
        return switch (phase) {
            case MORNING -> 60;
            case TRADING -> 50;
            case EVENING -> 60;
            case WEEKEND -> 70;
        };
    }

    @Override public TodayContent load(TodayMoment moment) {
        List<AlertView> all = alerts.get().orElse(List.of());
        List<TodayLine> lines = all.stream().filter(view -> switch (view.state()) {
            case FRESH, PROPOSED -> true;
            // What waits for something that has no distance, e.g. for any order to be filled, is never near.
            case ARMED, WAITING -> view.distance() != null;
            case DONE, OFF, EXPIRED -> false;
        }).limit(MOST).map(view -> line(view, moment)).toList();
        return TodayContent.of(lines);
    }

    private static TodayLine line(AlertView view, TodayMoment moment) {
        // The time stands in front, so what it reported yesterday must not read "heute".
        Alert alert = view.alert().later();
        String name = TodayText.name(alert.name());
        TodayLine line = TodayLine.of(alert.id(), name.isEmpty() ? TodayText.capital(alert.text()) : name).own(true).detail(detail(view, moment));
        line = switch (view.state()) {
            case FRESH -> line.lead(TodayText.moment(alert.last().time(), moment.today()).replace(" Uhr", ""))
                    .note(alert.last().headline().isEmpty() ? alert.text() : alert.last().headline()).value("ausgelöst");
            case PROPOSED -> line.note(name.isEmpty() ? "" : alert.text()).value("Vorschlag");
            case WAITING -> line.note(name.isEmpty() ? "" : alert.text()).value("wartet");
            default -> line.note(name.isEmpty() ? "" : alert.text()).value(view.distance() == null ? "" : view.distance().text());
        };
        TodayTarget target = TodayTarget.in(PanelKind.ALERTS, alert.id());
        return line.to(alert.instrument() == null ? target : target.about(alert.instrument(), alert.listing()));
    }

    private static String detail(AlertView view, TodayMoment moment) {
        Alert alert = view.alert();
        StringBuilder text = new StringBuilder(alert.line());
        if (view.state() == AlertView.State.FRESH) {
            text.append("\nAusgelöst ").append(TodayText.moment(alert.last().time(), moment.today()));
            if (!alert.last().detail().isEmpty()) text.append("\n").append(alert.last().detail());
        }
        if (!view.waiting().isEmpty()) text.append("\n").append(view.waiting());
        if (!alert.note().isEmpty()) text.append("\n").append(alert.note());
        if (!alert.by().isEmpty()) text.append("\nVon: ").append(alert.by());
        return text.toString();
    }
}
