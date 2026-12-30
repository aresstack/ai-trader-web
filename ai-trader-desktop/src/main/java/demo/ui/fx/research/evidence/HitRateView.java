package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceRanking;
import com.aresstack.aitrader.application.evidence.EvidenceSearch;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.application.evidence.ShareReading;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.screener.SplitPlaces;
import demo.ui.fx.research.screener.StockInstruments;
import demo.ui.fx.research.screener.ViewMemory;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.trading.TradingActions;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.MenuDividers;
import demo.ui.fx.ui.MultiChoiceMenu;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * The window "Trefferquoten": all measured signals side by side, the best on top, and beside them the record of the selected
 * one with the shares that show it at the moment. The user says where and when the signals were given and for how long he
 * holds; or he looks only at what the share he has open shows right now.
 */
final class HitRateView extends BorderPane implements AutoCloseable {
    /** Below this width the detail stands under the list instead of beside it, unless the window is too low for that. */
    private static final double NARROW = 900, LOW = 460;
    /** The width at which record and shares fit side by side; the detail takes it only in a wide window. */
    private static final double DETAIL = EvidenceCard.WIDTH + 44, WIDE_DETAIL = DETAIL + 330, WIDE = 1560;
    private static final String SHARE = "share", SIGNAL = "hit-rates-signal";
    private static final String MEASURABLE = "Messbar heißt: Der Unterschied zeigt sich in den älteren zwei Dritteln der Kurse und noch einmal im neuesten Drittel. "
            + "Bei so vielen Signalen sieht im Schnitt trotzdem eines nur durch Zufall messbar aus.\n\n";

    /** What the share the user has open gives at the moment, by the id of the signal. */
    private record ShareNow(String isin, int recent, Situation situation, Map<String, LocalDate> signals, String problem) {
    }

    /** What the detail shows; when nothing of it has changed it stays as it is. */
    private record Detail(EvidenceRanking.Row row, Situation situation, int days) {
    }

    private final ResearchServices services;
    private final Executor worker;
    private final FxWorkspace workspace;
    private final String panel;
    private final Evidence evidence;
    private final ViewMemory.Window memory;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.HIT_RATES.label());

    private final ChoiceMenu<String> places = new ChoiceMenu<>("Wo die Aktien zu Hause sind, an denen gemessen wurde");
    private final ChoiceMenu<Situation.Trend> trends = new ChoiceMenu<>("Wohin die Aktie selbst lief, als sie das Signal gab");
    private final ChoiceMenu<Situation.Phase> phases = new ChoiceMenu<>("Wie es dem Gesamtmarkt ging, als das Signal kam");
    private final ChoiceMenu<Integer> held = new ChoiceMenu<>("Haltedauer: So viele Handelstage nach dem Signal wird gemessen");
    private final MultiChoiceMenu<EvidenceFamily> kinds = new MultiChoiceMenu<EvidenceFamily>("Welche Arten von Signalen", "Alle Signale").narrowing();
    private final SearchField search = new SearchField("Signal suchen");
    private final Label summary = new Label();
    private final MeasureState state;

    private final HitRateTable table;
    private final EmptyState none = new EmptyState(Icons.TARGET, "");
    private final EvidenceCard card;
    private final SignalShares shares;
    private final ScrollPane detail;
    private final SplitPane split = new SplitPane();
    private final SplitPlaces dividers;
    private final EmptyState empty = new EmptyState(Icons.FLASK, "");

    private final List<Subscription> subscriptions = new ArrayList<>();
    /** Set while a refresh is already on its way; the measurement reports several times a second. */
    private final AtomicBoolean coming = new AtomicBoolean();
    private HitRateChoice choice;
    /** The share the other windows look at; null as long as there is none. */
    private Instrument share;
    private ShareNow shareNow;
    /** The share the user turned to from here: it is no reason to turn away from what he reads. */
    private String followed = "";
    private Detail detailed;
    private LocalDate newestDay;
    private boolean closed;

    /** @param panel id of the window this is the content of */
    HitRateView(ResearchServices services, Executor worker, FxWorkspace workspace, String panel) {
        this.services = services;
        this.worker = worker;
        this.workspace = workspace;
        this.panel = panel;
        evidence = services.findOr(Evidence.class, Evidence.none());
        ViewMemory all = services.findOr(ViewMemory.class, new ViewMemory(null, Runnable::run));
        memory = all.window(panel);
        choice = HitRateChoice.read(memory, services.find(TraderProfiles.class).orElse(null));
        state = new MeasureState(evidence);
        getStyleClass().add("hit-rates");
        setId("hit-rates-view");

        boolean warrants = EvidenceCard.warrants(services);
        table = new HitRateTable(warrants);
        table.view().setPlaceholder(none);
        table.onPicked(line -> {
            memory.keep(SIGNAL, line.id());
            detail(line);
        });
        table.menu(this::menu);
        card = new EvidenceCard(evidence, warrants, days -> choose(choice.held(days)));
        card.offer(() -> table.selected().map(this::items).orElse(List.of()));
        StoredPrices prices = new StoredPrices(services, null);
        shares = new SignalShares(evidence, worker, signal -> prices.recent(signal, SignalCourse.BARS), new SignalShares.Acts() {
            @Override public void follow(SignalCourse.Prices one) {
                followed = one.instrument().isin();
                if (workspace != null) workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, one.instrument(), one.listing()).from(panel));
            }

            @Override public void open(SignalCourse.Prices one) {
                if (workspace != null) StockInstruments.chart(one.instrument().id(), workspace);
            }

            @Override public List<MenuItem> menu(SignalCourse.Prices one, Node owner) {
                List<MenuItem> items = new ArrayList<>();
                items.add(item("Chart", () -> open(one)));
                items.add(new SeparatorMenuItem());
                InstrumentActions.Target target = new InstrumentActions.Target(one.instrument(), one.listing(), null, PanelKind.HIT_RATES, owner);
                services.find(InstrumentActions.class).ifPresent(actions -> items.addAll(actions.items(target)));
                return MenuDividers.tidy(items);
            }
        });
        shares.onPhase(phase -> choose(standing().of(phase)));

        detail = new ScrollPane(new HitRateDetail(card, shares));
        detail.setId("hit-rates-detail");
        detail.getStyleClass().add("hit-rates-detail");
        detail.setFitToWidth(true);
        detail.setFitToHeight(true);
        detail.setMinWidth(0);
        StackPane list = new StackPane(table.view());
        list.setMinWidth(0);
        split.setId("hit-rates-split");
        split.getItems().addAll(list, detail);
        dividers = new SplitPlaces(split, all);
        setTop(toolbar());
        setCenter(new StackPane(split, empty));
        empty.setVisible(false);
        widthProperty().addListener(observable -> turn());
        heightProperty().addListener(observable -> turn());

        table.select(memory.own(SIGNAL).orElse(""));
        say();
        refresh(true);
        subscriptions.add(evidence.observe(() -> {
            if (coming.compareAndSet(false, true)) Platform.runLater(() -> {
                coming.set(false);
                refresh(false);
            });
        }));
        services.find(HitRateDesk.class).ifPresent(desk -> subscriptions.add(desk.window(wish -> Platform.runLater(() -> ask(wish)))));
    }

    // ---- toolbar

    private Node toolbar() {
        places.setId("hit-rates-place");
        places.add(Situation.Market.ANY.name(), "Alle Märkte").add(Situation.Market.US.name(), "USA").add(Situation.Market.GERMANY.name(), "Deutschland")
                .add(Situation.Market.EURO.name(), "Übriger Euroraum");
        places.setOnChosen(place -> choose(place.equals(SHARE) ? choice.ofShare() : standing().of(Situation.Market.valueOf(place))));
        trends.setId("hit-rates-trend");
        trends.add(Situation.Trend.ANY, "Jeder Trend").add(Situation.Trend.UP, "Im Aufwärtstrend").add(Situation.Trend.SIDEWAYS, "Ohne klaren Trend")
                .add(Situation.Trend.DOWN, "Im Abwärtstrend");
        trends.setOnChosen(trend -> choose(standing().of(trend)));
        phases.setId("hit-rates-phase");
        for (Situation.Phase phase : Situation.Phase.values()) phases.add(phase, phase(phase));
        phases.setOnChosen(phase -> choose(standing().of(phase)));
        held.setId("hit-rates-days");
        for (int days : EvidenceReport.HOLDING_DAYS) held.add(days, "nach " + days + (days == 1 ? " Tag" : " Tagen"));
        held.setOnChosen(days -> choose(choice.held(days)));
        kinds.setId("hit-rates-kinds");
        for (EvidenceFamily family : EvidenceFamily.values()) kinds.add(family, family.label());
        kinds.setOnChosen(chosen -> choose(choice.of(chosen)));
        AdvisorMay.choose(kinds, kinds::choices);
        search.setId("hit-rates-search");
        search.setPrefWidth(170);
        search.textProperty().addListener((observable, before, text) -> refresh(true));
        summary.setId("hit-rates-summary");
        summary.getStyleClass().add("muted");
        summary.setMinWidth(0);
        summary.setTooltip(MeasureState.tip(MEASURABLE + EvidenceText.LIMITS));
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        FitRow row = new FitRow(Ui.GAP);
        row.getStyleClass().add("toolbar");
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinHeight(Ui.TOOLBAR_HEIGHT);
        row.setPrefHeight(Ui.TOOLBAR_HEIGHT);
        row.setMaxHeight(Ui.TOOLBAR_HEIGHT);
        row.getChildren().addAll(places, trends, phases, held, kinds, row.givesWay(search, Ui.GAP), space, summary, row.givesWay(state, Ui.GAP));
        row.shrinks(summary);
        return row;
    }

    private static String phase(Situation.Phase phase) {
        return switch (phase) {
            case ANY -> "Jede Marktphase";
            case RISING -> "Gesamtmarkt steigt";
            case MIXED -> "Gesamtmarkt unentschieden";
            case FALLING -> "Gesamtmarkt fällt";
        };
    }

    /** What belongs into the menu of the window. */
    List<MenuItem> options() {
        Menu recent = new Menu("Als „gerade“ gilt");
        ToggleGroup group = new ToggleGroup();
        for (int days : HitRateChoice.RECENT) {
            RadioMenuItem item = new RadioMenuItem(SignalShares.within(days));
            item.setToggleGroup(group);
            item.setSelected(days == choice.recent());
            item.setOnAction(event -> choose(choice.within(days)));
            recent.getItems().add(item);
        }
        return List.of(table.columns().menu(), recent, TraderProfilePane.menuItem(services, this));
    }

    private static MenuItem item(String text, Runnable run) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> run.run());
        return item;
    }

    // ---- what is wanted

    /** The user has chosen something else. */
    private void choose(HitRateChoice next) {
        if (next.equals(choice)) return;
        choice = next;
        choice.keep(memory);
        say();
        refresh(true);
    }

    /** What is chosen, starting from the situation of the share when only its signals are shown: whoever then picks another trend goes on from there. */
    private HitRateChoice standing() {
        return choice.share() ? choice.of(situation()) : choice;
    }

    /** The situation the figures are about. */
    private Situation situation() {
        return !choice.share() ? choice.situation() : shareNow == null ? Situation.ANY : shareNow.situation();
    }

    /** Somebody wants to see one signal, e.g. from its small card. */
    private void ask(HitRateDesk.Wish wish) {
        if (closed) return;
        EvidenceSubject wanted = evidence.subject(wish.signal()).orElse(null);
        HitRateChoice next = choice.of(wish.situation()).held(wish.days());
        if (wanted != null && !next.families().isEmpty() && !next.families().contains(wanted.family())) next = next.of(Set.of());
        search.setText("");
        table.select(wish.signal());
        memory.keep(SIGNAL, wish.signal());
        detailed = null;
        choose(next);
        refresh(true);
        table.reveal();
    }

    /** Another window turned to a security; of a warrant the share behind it counts. */
    void selected(Instrument instrument) {
        if (instrument == null || closed) return;
        Instrument meant = services.findOr(ProductLinks.class, ProductLinks.none()).subject(instrument);
        if (meant.isIndex() || meant.isin() == null || meant.isin().isBlank()) return;
        shares.focus(meant.isin());
        if (meant.isin().equalsIgnoreCase(followed) && share != null) return;
        followed = "";
        if (share != null && share.isin().equalsIgnoreCase(meant.isin())) return;
        share = meant;
        say();
        if (choice.share()) refresh(true);
    }

    /** Shows the choices on their drop-downs. */
    private void say() {
        places.entries(share == null ? List.of() : List.of(new ChoiceMenu.Entry<>(SHARE, share.name(), "", "Nur die Signale, die diese Aktie gerade zeigt")));
        places.setWanted(choice.share() && share != null ? SHARE : situation().market().name());
        trends.setWanted(situation().trend());
        phases.setWanted(situation().phase());
        held.setWanted(choice.days());
        kinds.setChosen(choice.families());
        table.recent(choice.recent() == 1 ? "dem letzten Handelstag" : "den letzten " + choice.recent() + " Handelstagen");
        title.set(PanelKind.HIT_RATES.label() + (choice.share() && share != null ? " – " + share.name() : ""));
    }

    /** What can be chosen: markets nobody has measured yet are greyed out, and the present state of the market is named. */
    private void available() {
        for (Situation.Market market : Situation.Market.values()) {
            if (market == Situation.Market.ANY) continue;
            Situation there = new Situation(market, null, null);
            boolean measured = evidence.subjects().stream().anyMatch(subject -> evidence.report(subject.id(), there).isPresent());
            String label = market == Situation.Market.US ? "USA" : market == Situation.Market.GERMANY ? "Deutschland" : "Übriger Euroraum";
            places.setAvailable(market.name(), measured, label, "noch nicht gemessen");
        }
        Situation.Phase present = evidence.phase(situation().market());
        for (Situation.Phase phase : Situation.Phase.values()) {
            phases.setAvailable(phase, true, phase(phase) + (phase != Situation.Phase.ANY && phase == present ? " (gerade)" : ""), "");
        }
    }

    // ---- filling

    /** @param byUser whether the user asked for something else, and not only new figures came */
    private void refresh(boolean byUser) {
        if (closed) return;
        EvidenceStatus status = evidence.status();
        state.show(status);
        boolean results = status.hasResults();
        split.setVisible(results);
        empty.setVisible(!results);
        summary.setVisible(results);
        if (!results) {
            nothing(status);
            return;
        }
        if (!Objects.equals(newestDay, status.newestDay())) {
            newestDay = status.newestDay();
            shareNow = null;
            shares.forget();
        }
        if (choice.share() && share != null && !read()) return;
        available();
        EvidenceRanking ranking = choice.share() && share != null
                ? EvidenceRanking.given(evidence, shareNow.signals().keySet(), situation(), choice.days(), choice.families())
                : EvidenceRanking.of(evidence, situation(), choice.days(), choice.families());
        summary.setText(EvidenceText.number(ranking.count(Verdict.BETTER)) + " besser, " + EvidenceText.number(ranking.count(Verdict.WORSE)) + " schlechter, "
                + EvidenceText.number(ranking.count(Verdict.NO_DIFFERENCE) + ranking.count(Verdict.TOO_FEW)) + " ohne messbaren Unterschied");
        table.show(lines(ranking), byUser);
        placeholder(ranking);
        Optional<HitRateLine> line = table.selected().or(() -> table.view().getItems().stream().findFirst());
        line.ifPresent(one -> {
            table.select(one.id());
            detail(one);
        });
        detail.setVisible(detailed != null);
    }

    /** What the share gives at the moment; false while that is being looked up. */
    private boolean read() {
        String isin = share.isin();
        int recent = choice.recent();
        if (shareNow != null && shareNow.isin().equals(isin) && shareNow.recent() == recent) return true;
        Situation measured = evidence.situation(isin);
        if (!measured.equals(Situation.ANY)) {
            shareNow = now(isin, recent, measured, evidence.signals(isin, recent));
            say();
            return true;
        }
        ShareReading.Reader reader = services.find(ShareReading.Reader.class).orElse(null);
        if (reader == null) {
            shareNow = new ShareNow(isin, recent, Situation.ANY, Map.of(), "Diese Aktie ist nicht gemessen.");
            return true;
        }
        none.loading("Die Kurse von " + share.name() + " werden durchsucht").reason("").action(null, null);
        table.show(List.of(), true);
        worker.execute(() -> {
            ShareNow found;
            try {
                ShareReading reading = reader.read(isin, recent);
                found = now(isin, recent, reading.situation(), reading.signals());
            } catch (Exception unknown) {
                found = new ShareNow(isin, recent, Situation.ANY, Map.of(), unknown instanceof IllegalArgumentException ? unknown.getMessage()
                        : "Die Kurse dieser Aktie sind gerade nicht zu haben.");
            }
            ShareNow told = found;
            Platform.runLater(() -> {
                if (closed || share == null || !share.isin().equals(isin)) return;
                shareNow = told;
                say();
                refresh(true);
            });
        });
        return false;
    }

    private static ShareNow now(String isin, int recent, Situation situation, List<SignalDay> signals) {
        Map<String, LocalDate> days = new HashMap<>();
        for (SignalDay signal : signals) days.merge(signal.subject(), signal.day(), (one, other) -> one.isAfter(other) ? one : other);
        return new ShareNow(isin, recent, situation, days, "");
    }

    private List<HitRateLine> lines(EvidenceRanking ranking) {
        Map<String, List<SignalDay>> showing = evidence.showing(situation(), choice.recent());
        String text = search.getText() == null ? "" : search.getText().strip();
        Set<String> found = text.isEmpty() ? null : EvidenceSearch.find(evidence.subjects(), text).stream().map(EvidenceSubject::id).collect(Collectors.toSet());
        boolean warrants = EvidenceCard.warrants(services);
        List<HitRateLine> lines = new ArrayList<>();
        for (int i = 0; i < ranking.rows().size(); i++) {
            EvidenceRanking.Row row = ranking.rows().get(i);
            String id = row.subject().id();
            if (found != null && !found.contains(id)) continue;
            LocalDate given = choice.share() && share != null ? shareNow.signals().get(id) : null;
            lines.add(new HitRateLine(i, row, warrants, showing.getOrDefault(id, List.of()).size(), given));
        }
        return lines;
    }

    /** What stands in the table when nothing fits. */
    private void placeholder(EvidenceRanking ranking) {
        if (!table.view().getItems().isEmpty()) return;
        String text = search.getText() == null ? "" : search.getText().strip();
        none.reason("");
        if (!ranking.rows().isEmpty() && !text.isEmpty()) {
            none.show(Icons.SEARCH, "Kein Signal heißt hier „" + text + "“.").action("Alle zeigen", () -> search.setText(""));
        } else if (choice.share() && share != null) {
            none.show(Icons.TARGET, !shareNow.problem().isEmpty() ? shareNow.problem() : share.name() + " hat " + SignalShares.within(choice.recent()) + " kein Signal gezeigt.")
                    .action("Alle Signale zeigen", () -> choose(standing().of(situation().market())));
        } else {
            none.show(Icons.TARGET, "Kein Signal passt zu dieser Auswahl.").action("Alle zeigen", () -> choose(choice.of(Set.of())));
        }
    }

    /** Before the first measurement: what the program is doing and what it waits for. */
    private void nothing(EvidenceStatus status) {
        switch (status.state()) {
            case MEASURING -> empty.loading("Die Trefferquoten werden gemessen" + (status.total() > 0 ? ": " + EvidenceText.number(status.done()) + " von "
                    + EvidenceText.number(status.total()) + " Aktien" : "")).action("Anhalten", evidence::pause);
            case WAITING, READY -> empty.show(Icons.FLASK, "Noch nichts gemessen.")
                    .reason(status.message().isEmpty() ? "Die Messung beginnt, sobald Tageskurse gesammelt sind." : status.message()).action(null, null);
            case PAUSED -> empty.show(Icons.PAUSE, status.message().isEmpty() ? "Die Messung ist angehalten." : status.message()).action("Fortsetzen", evidence::resume);
        }
    }

    private void detail(HitRateLine line) {
        Situation there = line.row().report().map(EvidenceReport::situation).orElse(situation());
        Detail next = new Detail(line.row(), there, choice.days());
        if (!next.equals(detailed)) card.show(line.row(), there, choice.days());
        detailed = next;
        detail.setVisible(true);
        shares.show(line.id(), situation(), choice.recent());
    }

    // ---- one signal

    private ContextMenu menu(HitRateLine line) {
        table.select(line.id());
        detail(line);
        List<MenuItem> items = new ArrayList<>();
        items.add(item("Berater fragen", card::ask));
        items.addAll(items(line));
        return new ContextMenu(items.toArray(MenuItem[]::new));
    }

    /** What can be done with a signal besides asking about it. */
    private List<MenuItem> items(HitRateLine line) {
        if (line.signal().family() != EvidenceFamily.STRATEGY || share == null || workspace == null) return List.of();
        return List.of(item("Strategien prüfen für " + share.name(), () -> TradingActions.checkStrategies(workspace, share, null)));
    }

    // ---- where things stand

    private void turn() {
        if (getWidth() <= 0 || getHeight() <= 0) return;
        Orientation wanted = getWidth() < NARROW && getHeight() > LOW ? Orientation.VERTICAL : Orientation.HORIZONTAL;
        if (split.getOrientation() == wanted && split.getUserData() != null) {
            dividers.resized();
            return;
        }
        split.setUserData(wanted);
        split.setOrientation(wanted);
        if (wanted == Orientation.VERTICAL) dividers.arranged("hit-rates-above", () -> new double[] {0.42});
        else dividers.arranged("hit-rates-beside", () -> new double[] {1 - Math.min(0.6, (getWidth() >= WIDE ? WIDE_DETAIL : DETAIL) / Math.max(1, getWidth()))});
    }

    ReadOnlyStringProperty titleProperty() {
        return title.getReadOnlyProperty();
    }

    @Override public void close() {
        closed = true;
        shares.close();
        card.close();
        subscriptions.forEach(Subscription::close);
    }
}
