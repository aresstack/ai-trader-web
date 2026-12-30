package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackPlan;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ToggleIconButton;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

/** Where an entry would make sense, where the idea has failed, and what to wait for; one click sets an alarm for it. */
final class PlanBox extends VBox implements AutoCloseable {
    private final Optional<AlertDesk> alerts;
    private final Subscription watching;
    private final Label zone = PullbackUi.whole("", "figure", "strong"), stop = PullbackUi.whole("", "figure", "strong"), risk = PullbackUi.whole("", "caption");
    private final Label wait = PullbackUi.wrapped("");
    private final ToggleIconButton bell = new ToggleIconButton(Icons.BELL, "Alarm setzen");
    private Pullback pullback;
    private PullbackPlan plan;

    PlanBox(Optional<AlertDesk> alerts) {
        super(4);
        this.alerts = alerts;
        setId("pullback-plan");
        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(3);
        grid.addRow(0, PullbackUi.tip(PullbackUi.whole("Einstiegszone", "muted"), "Zwischen dem Tief des Rückgangs und dem letzten Kurs, höchstens eine übliche Tagesspanne breit"), zone);
        HBox below = new HBox(6, stop, risk);
        below.setAlignment(Pos.BASELINE_LEFT);
        grid.addRow(1, PullbackUi.tip(PullbackUi.whole("Stopp", "muted"), "Fällt der Kurs darunter, ist die Idee gescheitert"), below);
        bell.setId("pullback-alarm");
        bell.setOnAction(event -> ring());
        HBox.setHgrow(wait, Priority.ALWAYS);
        wait.setMaxWidth(Double.MAX_VALUE);
        HBox trigger = new HBox(6, wait, bell);
        trigger.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(PullbackUi.title("Einstieg"), grid, trigger);
        watching = alerts.map(desk -> desk.onChange(() -> Platform.runLater(this::refresh))).orElse(() -> { });
    }

    void show(Pullback next, PullbackPlan found) {
        pullback = next;
        plan = next.noLoss() ? null : found;
        PullbackUi.show(this, plan != null);
        if (plan == null) return;
        String currency = next.stock().currency();
        zone.setText(PullbackText.price(plan.entryLow()) + " bis " + PullbackText.price(plan.entryHigh(), currency));
        stop.setText(PullbackText.price(plan.stop(), currency));
        risk.setText(PullbackText.percent(-plan.risk()));
        PullbackUi.tip(risk, "So viel ginge bis zum Stopp verloren, vom oberen Rand der Einstiegszone gerechnet");
        wait.setText(plan.waitFor());
        refresh();
    }

    private static String key(Pullback pullback) {
        return "pullback/" + pullback.isin();
    }

    private Optional<Alert> set() {
        return pullback == null ? Optional.empty() : alerts.flatMap(desk -> desk.find(key(pullback)));
    }

    private void refresh() {
        if (plan == null || pullback == null) return;
        Optional<Alert> there = set();
        bell.setDisable(alerts.isEmpty());
        bell.setSelected(there.isPresent());
        bell.setTooltip(PullbackUi.tip(alerts.isEmpty() ? "Kursalarme sind hier nicht verfügbar."
                : there.map(alert -> "Alarm ist gesetzt: " + alert.text() + ". Ein Klick löscht ihn.")
                .orElse("Alarm, sobald ein Tag über " + PullbackText.price(plan.trigger(), pullback.stock().currency()) + " schließt")));
    }

    private void ring() {
        alerts.ifPresent(desk -> {
            Optional<Alert> there = set();
            if (there.isPresent()) desk.remove(there.get().id());
            else {
                desk.add(AlertRequest.above(pullback.stock().instrument(), pullback.stock().listing(), BigDecimal.valueOf(plan.trigger()).setScale(plan.trigger() >= 1 ? 2 : 4, RoundingMode.HALF_UP))
                        .atClose().by("Rücksetzer").note("Nach dem Rückgang vom " + PullbackText.day(pullback.drop().worstDay()) + " (" + PullbackText.percent(pullback.drop().percent())
                                + "): Der Kurs dreht nach oben.").key(key(pullback)));
            }
        });
        refresh();
    }

    @Override public void close() {
        watching.close();
    }
}
