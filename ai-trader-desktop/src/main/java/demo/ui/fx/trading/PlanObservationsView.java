package demo.ui.fx.trading;

import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import demo.ui.fx.trading.PlanObservation.Candidate;
import demo.ui.fx.trading.PlanObservation.Kind;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.time.Clock;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * The observations a plan rests on. What is recorded stays as it was written: its source, how
 * current the data was and the date as known then. When the same thing looks different later,
 * that is shown next to the original and marked as noticed afterwards, never written into it.
 */
public final class PlanObservationsView extends VBox implements AutoCloseable {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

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
    private final FlowPane manual;

    private TradePlan plan;
    private boolean current;
    private List<Candidate> candidates = List.of();

    private final Executor worker;
    private final Function<InstrumentRef, Optional<Instrument>> instruments;

    /** @param instruments finds a plan's underlying as an instrument when the window has none in focus for it */
    public PlanObservationsView(PlanObservationStore store, ResearchServices research, Clock clock, Executor worker,
                                Function<InstrumentRef, Optional<Instrument>> instruments) {
        super(6);
        this.store = store;
        this.sources = new PlanObservationSources(research, clock);
        this.clock = clock;
        this.async = new Async(worker);
        this.worker = worker == null ? Runnable::run : worker;
        this.instruments = instruments;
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
        add.setMinWidth(Region.USE_PREF_SIZE);
        kind.setMinWidth(Region.USE_PREF_SIZE);
        manual = new FlowPane(6, 4, kind, text, source, knownDate, add);
        manual.setAlignment(Pos.CENTER_LEFT);
        manual.widthProperty().addListener((observable, before, width) -> text.setPrefWidth(Math.max(160, Math.min(340, width.doubleValue() - 12))));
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
        Set<String> keys = keys(shown.id().value());
        async.run(() -> sources.candidates(shown.underlyingInstrument(), resolve(shown, instrument), keys), found -> {
            candidates = found;
            noteChanges(found);
            render();
        }, failure -> render());
    }

    /**
     * A plan was just created: what is known now is its starting point and is recorded without
     * further clicks, together with the message that triggered the thesis.
     */
    public void planCreated(TradePlan created, Instrument instrument, Candidate trigger) {
        plan = created;
        if (trigger != null) record(trigger);
        String planId = created.id().value();
        int version = created.current().number();
        // Not tied to what the window shows next: the starting point is kept even when the user moves on meanwhile.
        worker.execute(() -> {
            List<Candidate> found;
            try {
                found = sources.candidates(created.underlyingInstrument(), resolve(created, instrument), Set.of());
            } catch (RuntimeException unavailable) {
                return;
            }
            for (Candidate candidate : found) store.record(planId, version, candidate, clock.instant());
            Async.onFx(() -> {
                if (plan != null && plan.id().value().equals(planId)) render();
            });
        });
    }

    private Set<String> keys(String planId) {
        Set<String> keys = new HashSet<>();
        for (PlanObservation observation : store.of(planId)) keys.add(observation.key());
        return keys;
    }

    private Instrument resolve(TradePlan shown, Instrument instrument) {
        if (instrument != null || instruments == null) return instrument;
        try {
            return instruments.apply(shown.underlyingInstrument()).orElse(null);
        } catch (RuntimeException unavailable) {
            return null;
        }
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
                if (PlanObservationSources.differs(observation, candidate)) {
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
            hint.setText("Beim Speichern des Plans wird festgehalten, was dann bekannt ist.");
            hint.setVisible(true);
            hint.setManaged(true);
            return;
        }
        List<PlanObservation> known = observations();
        hint.setText("Noch nichts festgehalten.");
        hint.setVisible(known.isEmpty());
        hint.setManaged(known.isEmpty());
        int index = 0;
        for (PlanObservation observation : known) recorded.getChildren().add(block(observation, index++));
        List<Candidate> open = new ArrayList<>();
        for (Candidate candidate : candidates) {
            boolean held = known.stream().anyMatch(item -> item.kind() == candidate.kind() && item.key().equals(candidate.key()));
            if (!held) open.add(candidate);
        }
        if (open.isEmpty() || !current) return;
        available.getChildren().add(TradingUi.muted("Seitdem neu:"));
        int row = 0;
        for (Candidate candidate : open) {
            Label line = new Label(candidate.kind().label() + ": " + candidate.text()
                    + (candidate.knownDate().isEmpty() ? "" : ", " + candidate.knownDate())
                    + (candidate.source().isEmpty() ? "" : " · " + candidate.source()));
            line.setWrapText(true);
            Button take = new Button("Festhalten");
            take.setId("obs-take-" + row++);
            take.setMinWidth(Region.USE_PREF_SIZE);
            take.setOnAction(action -> {
                record(candidate);
                render();
            });
            HBox entry = new HBox(8, take, line);
            entry.setAlignment(Pos.CENTER_LEFT);
            available.getChildren().add(entry);
        }
    }

    /** What was known then; what differs now stands below it and is marked. */
    private VBox block(PlanObservation observation, int index) {
        Label head = new Label(observation.kind().label() + ": " + observation.text() + (observation.knownDate().isEmpty() ? "" : ", " + observation.knownDate()));
        head.setId("obs-" + index + "-text");
        head.setWrapText(true);
        List<String> facts = new ArrayList<>();
        if (!observation.source().isEmpty()) facts.add(observation.source());
        facts.add("Stand vom " + DAY.format((observation.dataAsOf() == null ? observation.recordedAt() : observation.dataAsOf()).atZone(ZoneId.systemDefault())));
        Label origin = TradingUi.muted(String.join(" · ", facts));
        origin.setId("obs-" + index + "-origin");
        origin.setTooltip(PlanPriceField.tip("Festgehalten am " + TradingText.stamp(observation.recordedAt())
                + (observation.dataAsOf() == null ? "" : ", die Angaben waren vom " + TradingText.stamp(observation.dataAsOf())) + "."));
        VBox box = new VBox(1, head, origin);
        int number = 0;
        for (PlanObservation.Change change : observation.changes()) {
            Label later = new Label("Geändert: " + change.text());
            later.setId("obs-" + index + "-change-" + number++);
            later.getStyleClass().add("plan-observation-change");
            later.setWrapText(true);
            later.setTooltip(PlanPriceField.tip("Bemerkt am " + TradingText.stamp(change.notedAt())));
            box.getChildren().add(later);
        }
        return box;
    }

    @Override public void close() {
        async.close();
    }
}
