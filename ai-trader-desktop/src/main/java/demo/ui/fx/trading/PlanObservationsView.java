package demo.ui.fx.trading;

import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import demo.ui.fx.trading.PlanObservation.Candidate;
import demo.ui.fx.trading.PlanObservation.Kind;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * The observations a plan rests on. What is recorded stays as it was written: its source, how
 * current the data was and the date as known then. When the same thing looks different later,
 * that is shown next to the original and marked as noticed afterwards, never written into it.
 */
public final class PlanObservationsView extends VBox implements AutoCloseable {
    private final PlanObservationStore store;
    private final PlanObservationSources sources;
    private final Clock clock;
    private final Async async;
    private final VBox recorded = new VBox(6);
    private final VBox available = new VBox(4);
    private final Label hint = TradingUi.muted("");
    private final ComboBox<Kind> kind = new ComboBox<>();
    private final TextField text = TradingUi.field("obs-text", "Was wurde beobachtet?", 300);
    private final TextField source = TradingUi.field("obs-source", "Quelle", 150);
    private final TextField knownDate = TradingUi.field("obs-known-date", "Termin, falls einer dazugehört", 190);
    private final Button add = new Button("Festhalten");
    private final HBox manual;

    private TradePlan plan;
    private boolean current;
    /** The plan just created whose starting point is still to be recorded; {@code null} otherwise. */
    private String recordAllFor;
    private List<Candidate> candidates = List.of();

    public PlanObservationsView(PlanObservationStore store, ResearchServices research, Clock clock, Executor worker) {
        super(6);
        this.store = store;
        this.sources = new PlanObservationSources(research, clock);
        this.clock = clock;
        this.async = new Async(worker);
        setId("plan-observations");
        getStyleClass().add("plan-observations");
        recorded.setId("obs-recorded");
        available.setId("obs-available");
        hint.setId("obs-hint");
        kind.getItems().setAll(Kind.NEWS, Kind.INSIDER, Kind.SECTOR, Kind.EVENT, Kind.NOTE);
        kind.setValue(Kind.NEWS);
        kind.setId("obs-kind");
        kind.setConverter(new StringConverter<>() {
            @Override public String toString(Kind value) {
                return value == null ? "" : value.label();
            }

            @Override public Kind fromString(String label) {
                return null;
            }
        });
        add.setId("obs-add");
        add.setOnAction(action -> addManual());
        text.setOnAction(action -> addManual());
        manual = new HBox(6, kind, text, source, knownDate, add);
        getChildren().addAll(hint, recorded, available, manual);
    }

    /**
     * Show the observations of a plan and look for what changed since they were recorded.
     *
     * @param instrument the underlying when it is known as an instrument; {@code null} otherwise
     * @param current    false for an earlier plan version, which is only read
     */
    public void show(TradePlan shown, Instrument instrument, boolean current) {
        boolean samePlan = plan != null && shown != null && plan.id().equals(shown.id());
        this.plan = shown;
        this.current = current;
        if (!samePlan) candidates = List.of();
        render();
        if (shown == null) {
            async.invalidate();
            return;
        }
        async.run(() -> sources.candidates(shown.underlyingInstrument(), instrument), found -> {
            candidates = found;
            if (shown.id().value().equals(recordAllFor)) {
                for (Candidate candidate : found) record(candidate);
            }
            recordAllFor = null;
            noteChanges(found);
            render();
        }, failure -> {
            recordAllFor = null;
            render();
        });
    }

    /**
     * A plan was just created: what is known now is its starting point and is recorded without
     * further clicks, together with the message that triggered the thesis.
     */
    public void planCreated(TradePlan created, Candidate trigger) {
        plan = created;
        if (trigger != null) record(trigger);
        recordAllFor = created.id().value();
    }

    public List<PlanObservation> observations() {
        return plan == null ? List.of() : store.of(plan.id().value());
    }

    private void record(Candidate candidate) {
        store.record(plan.id().value(), plan.current().number(), candidate, clock.instant());
    }

    private void noteChanges(List<Candidate> found) {
        for (PlanObservation observation : observations()) {
            if (observation.key().isEmpty()) continue;
            for (Candidate candidate : found) {
                if (candidate.kind() != observation.kind() || !candidate.key().equals(observation.key())) continue;
                if (!candidate.state().equals(observation.latestState())) {
                    store.noteChange(observation.id(), PlanObservationSources.changeText(observation, candidate), candidate.state(),
                            clock.instant());
                }
            }
        }
    }

    private void addManual() {
        if (plan == null || !current) return;
        if (text.getText().isBlank()) {
            text.requestFocus();
            return;
        }
        record(new Candidate(kind.getValue(), "", text.getText(), source.getText(), null, knownDate.getText(), ""));
        text.clear();
        source.clear();
        knownDate.clear();
        render();
    }

    private void render() {
        recorded.getChildren().clear();
        available.getChildren().clear();
        manual.setDisable(plan == null || !current);
        if (plan == null) {
            hint.setText("Mit dem Anlegen des Plans wird festgehalten, was dann zu Terminen, Insidermeldungen und Branchenabstand bekannt ist.");
            return;
        }
        List<PlanObservation> known = observations();
        hint.setText(known.isEmpty()
                ? "Noch nichts festgehalten. Einträge bleiben unverändert; was sich später ändert, steht daneben."
                : "Festgehaltenes bleibt unverändert. Was sich seit der Planung geändert hat, steht hervorgehoben daneben.");
        int index = 0;
        for (PlanObservation observation : known) recorded.getChildren().add(block(observation, index++));
        List<Candidate> open = new ArrayList<>();
        for (Candidate candidate : candidates) {
            boolean held = known.stream().anyMatch(item -> item.kind() == candidate.kind() && item.key().equals(candidate.key()));
            if (!held) open.add(candidate);
        }
        if (open.isEmpty() || !current) return;
        available.getChildren().add(TradingUi.muted("Seit der Planung neu verfügbar:"));
        int row = 0;
        for (Candidate candidate : open) {
            Label line = new Label(candidate.kind().label() + ": " + candidate.text()
                    + (candidate.knownDate().isEmpty() ? "" : " · " + candidate.knownDate())
                    + (candidate.source().isEmpty() ? "" : " · " + candidate.source()));
            line.setWrapText(true);
            Button take = new Button("Festhalten");
            take.setId("obs-take-" + row++);
            take.setOnAction(action -> {
                record(candidate);
                render();
            });
            available.getChildren().add(new HBox(8, take, line));
        }
    }

    private VBox block(PlanObservation observation, int index) {
        Label head = new Label(observation.kind().label() + ": " + observation.text());
        head.setId("obs-" + index + "-text");
        head.setWrapText(true);
        List<String> facts = new ArrayList<>();
        facts.add("Quelle: " + (observation.source().isEmpty() ? "nicht angegeben" : observation.source()));
        facts.add("Datenstand: " + (observation.dataAsOf() == null ? "nicht angegeben" : TradingText.stamp(observation.dataAsOf())));
        if (!observation.knownDate().isEmpty()) facts.add("Termin damals: " + observation.knownDate());
        facts.add("festgehalten am " + TradingText.stamp(observation.recordedAt()) + " in Planversion " + observation.planVersion());
        Label origin = TradingUi.muted(String.join(" · ", facts));
        origin.setId("obs-" + index + "-origin");
        VBox box = new VBox(1, head, origin);
        int number = 0;
        for (PlanObservation.Change change : observation.changes()) {
            Label later = new Label("Seit der Planung geändert, bemerkt am " + TradingText.stamp(change.notedAt()) + ": " + change.text());
            later.setId("obs-" + index + "-change-" + number++);
            later.getStyleClass().add("plan-observation-change");
            later.setWrapText(true);
            box.getChildren().add(later);
        }
        return box;
    }

    @Override public void close() {
        async.close();
    }
}
