package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.application.InstrumentMasterData;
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
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.PickInstrument.Chart;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.PastCases;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.product.ProductLink;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.screener.SplitPlaces;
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
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * The window "Trefferquoten": all measured signals side by side, the best on top, and beside them the record of the selected
 * one with the shares that show it at the moment. The user says where and when the signals were given and how long one would
 * have held the share, or looks only at what the share he has open shows right now.
 */
final class HitRateView extends BorderPane implements AutoCloseable {
    /** Below this width the detail stands under the list instead of beside it, unless the window is too low for that. */
    private static final double NARROW = 900, LOW = 460;
    /** Room for the record alone, and for the shares beside it in a window at least as wide as the last one. */
    private static final double DETAIL = EvidenceCard.WIDTH + 44, WIDE_DETAIL = DETAIL + 400, WIDE = 1600;
    /** While it is measuring the progress comes several times a second; the figures follow at their leisure. */
    private static final long LEISURE = TimeUnit.SECONDS.toNanos(2);
    private static final String SHARE = "share", SIGNAL = "hit-rates-signal";
    private static final String MEASURABLE = "Messbar heißt: Der Unterschied zeigt sich in den älteren zwei Dritteln der Kurse und noch einmal im neuesten Drittel. "
            + "Bei so vielen Signalen sieht im Schnitt trotzdem eines nur durch Zufall messbar aus.\n\n";

    /**
     * What the share the user has open gives at the moment.
     *
     * @param signals the newest day by the id of the signal
     * @param problem why nothing is known about it; else empty
     */
    private record ShareNow(String isin, int recent, Situation situation, Map<String, LocalDate> signals, String problem) {
        static ShareNow of(String isin, int recent, Situation situation, List<SignalDay> given) {
            Map<String, LocalDate> days = new HashMap<>();
            for (SignalDay signal : given) days.merge(signal.subject(), signal.day(), (one, other) -> one.isAfter(other) ? one : other);
            return new ShareNow(isin, recent, situation, days, "");
        }
    }

    /** What the card shows; as long as nothing of it changes the card stays as it is. */
    private record Detail(EvidenceRanking.Row row, Situation situation, int days) {
    }

    private final ResearchServices services;
    private final Executor worker;
    private final FxWorkspace workspace;
    private final Evidence evidence;
    private final ProductLinks links;
    private final ViewMemory.Window memory;

    private final ChoiceMenu<String> places = new ChoiceMenu<>("Wo die Aktien zu Hause sind, an denen gemessen wurde");
    private final ChoiceMenu<Situation.Trend> trends = new ChoiceMenu<>("Wohin die Aktie selbst lief, als sie das Signal gab");
    private final ChoiceMenu<Situation.Phase> phases = new ChoiceMenu<>("Wie es dem Gesamtmarkt ging, als das Signal kam");
    private final ChoiceMenu<Integer> held = new ChoiceMenu<>("So viele Handelstage nach dem Signal wird gemessen");
    private final MultiChoiceMenu<EvidenceFamily> kinds = new MultiChoiceMenu<EvidenceFamily>("Welche Arten von Signalen", "Alle Signale").narrowing();
    private final SearchField search = new SearchField("Signal suchen");
    private final Label summary = new Label();
    private final MeasureState state;

    private final HitRateTable table;
    private final EmptyState none = new EmptyState(Icons.TARGET, "");
    private final EvidenceCard card;
    private final SignalFinds finds;
    private final HitRateDetail detail;
    private final SplitPane split = new SplitPane();
    private final SplitPlaces dividers;
    private final EmptyState empty = new EmptyState(Icons.FLASK, "");

    private final List<Subscription> subscriptions = new ArrayList<>();
    /** Set while a refresh is already on its way. */
    private final AtomicBoolean coming = new AtomicBoolean();
    private HitRateChoice choice;
    /** What the linked windows look at, and the share behind it; null as long as there is none. */
    private Instrument named, focus;
    /** The share whose signals can be listed: the one in focus, but not one the user turned to from this very list. */
    private Instrument share;
    private ShareNow shareNow;
    /** The share the user turned to from here; empty once the other windows have followed. */
    private String followed = "";
    private Detail detailed;
    private Set<Situation.Market> measured = Set.of();
    private Instant figuresOf;
    private LocalDate newestDay;
    private long filledAt;
    /** Whether the table has been scrolled to the shown signal since somebody asked for one. */
    private boolean inView;
    private boolean closed;
    /** Where the daily prices come from; null as long as nobody has said it. */
    private ConnectionController bank;

    /**
     * @param workspace where shares are handed to; may be null
     * @param panel     id of the window this is the content of
     */
    HitRateView(ResearchServices services, Executor worker, FxWorkspace workspace, String panel) {
        this.services = services;
        this.worker = worker;
        this.workspace = workspace;
        evidence = services.findOr(Evidence.class, Evidence.none());
        links = services.findOr(ProductLinks.class, ProductLinks.none());
        ViewMemory all = services.findOr(ViewMemory.class, new ViewMemory(null, Runnable::run));
        memory = all.window(panel);
        choice = HitRateChoice.read(memory, services.find(TraderProfiles.class).orElse(null));
        state = new MeasureState(evidence);
        getStyleClass().add("hit-rates");
        setId("hit-rates-view");

        boolean warrants = EvidenceCard.warrants(services);
        table = new HitRateTable(warrants);
        table.view().setPlaceholder(none);
        table.onPicked(this::turnTo);
        table.menu(this::menu);
        card = new EvidenceCard(evidence, warrants, days -> choose(choice.held(days)));
        card.offer(() -> table.selected().map(this::items).orElse(List.of()));
        StoredPrices prices = new StoredPrices(services, null);
        SignalShares.Reader recent = signal -> prices.recent(signal, SignalCourse.BARS);
        SignalShares.Acts acts = new SignalShares.Acts() {
            @Override public void pick(String isin, InstrumentTransfer one, Chart chart) {
                if (workspace == null) return;
                // Nobody tells of a share the windows show already.
                followed = focus != null && focus.isin().equalsIgnoreCase(isin) ? "" : isin;
                if (one.resolved()) workspace.pick(one.instrument(), one.listing(), chart);
                else workspace.pick(one.instrumentId(), chart);
            }

            @Override public List<MenuItem> menu(SignalCourse.Prices one, Node owner) {
                List<MenuItem> items = new ArrayList<>();
                items.add(item("Chart", () -> pick(one.instrument().isin(), InstrumentTransfer.of(one.instrument(), one.listing()), Chart.IN_FRONT)));
                items.add(new SeparatorMenuItem());
                InstrumentActions.Target target = new InstrumentActions.Target(one.instrument(), one.listing(), null, PanelKind.HIT_RATES, owner);
                services.find(InstrumentActions.class).ifPresent(actions -> items.addAll(actions.items(target)));
                return MenuDividers.tidy(items);
            }
        };
        SignalShares shares = new SignalShares(evidence, worker, workspace, recent, acts);
        shares.onPhase(phase -> choose(choice.of(phase)));
        finds = new SignalFinds(evidence, memory, shares, new SignalCases(worker, workspace, this::past, recent, acts, evidence::current, warrants));

        detail = new HitRateDetail(card, card.figures(), finds);
        detail.setId("hit-rates-detail");
        StackPane list = new StackPane(table.view());
        list.setMinWidth(0);
        split.setId("hit-rates-split");
        split.getItems().addAll(list, detail);
        dividers = new SplitPlaces(split, all);
        empty.setId("hit-rates-nothing");
        setTop(toolbar());
        setCenter(new StackPane(split, empty));
        widthProperty().addListener(observable -> turn());
        heightProperty().addListener(observable -> turn());

        refresh(true);
        subscriptions.add(evidence.observe(() -> {
            if (coming.compareAndSet(false, true)) Platform.runLater(() -> {
                coming.set(false);
                refresh(false);
            });
        }));
        subscriptions.add(links.onChange(link -> Platform.runLater(() -> {
            if (named != null && link.instrument().sameAs(named)) follow(link);
        })));
        services.find(HitRateDesk.class).ifPresent(desk -> subscriptions.add(desk.window(wish -> Platform.runLater(() -> ask(wish)))));
    }

    /** Lets the window offer the login as long as there are no prices to measure on. */
    void login(ConnectionController connection) {
        bank = connection;
        subscriptions.add(Offline.follow(connection, () -> refresh(false)));
        refresh(false);
    }

    // ---- toolbar

    private Node toolbar() {
        places.setId("hit-rates-place");
        places.setAccessibleText("Markt");
        for (Situation.Market market : Situation.Market.values()) places.add(market.name(), name(market));
        places.setOnChosen(place -> {
            boolean one = place.startsWith(SHARE);
            if (!one || focus != null && place.equals(SHARE + focus.isin())) share = focus;
            if (one && choice.share()) refresh(true);
            else choose(one ? choice.ofShare() : choice.of(Situation.Market.valueOf(place)));
        });
        trends.setId("hit-rates-trend");
        trends.setAccessibleText("Trend der Aktie");
        for (Situation.Trend trend : Situation.Trend.values()) trends.add(trend, name(trend));
        trends.setOnChosen(trend -> choose(choice.of(trend)));
        phases.setId("hit-rates-phase");
        phases.setAccessibleText("Marktphase");
        for (Situation.Phase phase : Situation.Phase.values()) phases.add(phase, name(phase));
        phases.setOnChosen(phase -> choose(choice.of(phase)));
        held.setId("hit-rates-days");
        held.setAccessibleText("Haltedauer");
        for (int days : EvidenceReport.HOLDING_DAYS) held.add(days, days == 1 ? "nach 1 Tag" : "nach " + days + " Tagen");
        held.setOnChosen(days -> choose(choice.held(days)));
        kinds.setId("hit-rates-kinds");
        kinds.setAccessibleText("Art der Signale");
        for (EvidenceFamily family : EvidenceFamily.values()) kinds.add(family, family.label());
        kinds.setOnChosen(chosen -> choose(choice.of(chosen)));
        AdvisorMay.choose(kinds, kinds::choices);
        search.setId("hit-rates-search");
        search.setPrefWidth(170);
        search.textProperty().addListener((observable, before, text) -> refresh(true));
        summary.setId("hit-rates-summary");
        summary.getStyleClass().add("muted");
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        FitRow row = new FitRow(Ui.GAP);
        // The figures of the measurement say nothing one could do something with: they leave before anything else.
        Node figures = row.givesWay(summary, Ui.GAP);
        row.getChildren().addAll(held, kinds, row.givesWay(search, Ui.GAP), space, figures, row.givesWay(state, Ui.GAP));
        return new HitRateBar(List.of(places, trends, phases), row, List.of(held, kinds, search));
    }

    private static String name(Situation.Market market) {
        return switch (market) {
            case ANY -> "Alle Märkte";
            case US -> "USA";
            case GERMANY -> "Deutschland";
            case EURO -> "Übriger Euroraum";
        };
    }

    private static String name(Situation.Trend trend) {
        return switch (trend) {
            case ANY -> "Jeder Trend";
            case UP -> "Im Aufwärtstrend";
            case SIDEWAYS -> "Ohne klaren Trend";
            case DOWN -> "Im Abwärtstrend";
        };
    }

    private static String name(Situation.Phase phase) {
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
            RadioMenuItem item = new RadioMenuItem(days == 1 ? "der letzte Handelstag" : "die letzten " + days + " Handelstage");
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
        refresh(true);
    }

    /** Whether only the signals of one share are listed. */
    private boolean ofShare() {
        return choice.share() && share != null;
    }

    /** The situation the figures are about: the one the share is in, else the chosen one as far as it is measured. */
    private Situation situation() {
        if (ofShare()) return shareNow == null ? Situation.ANY : shareNow.situation();
        Situation wanted = choice.situation();
        return wanted.market() == Situation.Market.ANY || measured.contains(wanted.market()) ? wanted : new Situation(Situation.Market.ANY, wanted.trend(), wanted.phase());
    }

    /** Somebody wants to see one signal, e.g. from its small card. */
    private void ask(HitRateDesk.Wish wish) {
        if (closed) return;
        HitRateChoice next = choice.of(wish.situation()).held(wish.days());
        EvidenceFamily family = evidence.subject(wish.signal()).map(EvidenceSubject::family).orElse(null);
        if (!next.families().isEmpty() && !next.families().contains(family)) next = next.of(Set.of());
        search.setText("");
        memory.put(SIGNAL, wish.signal());
        choice = next;
        choice.keep(memory);
        inView = false;
        refresh(true);
    }

    /** Another window turned to a security; of a warrant the share behind it counts. */
    void selected(Instrument instrument) {
        if (closed || instrument == null) return;
        named = instrument;
        follow(links.focus(instrument));
    }

    private void follow(ProductLink link) {
        // The share behind a product is looked up; as soon as it is found this is called again.
        if (link.product() && !link.known()) return;
        Instrument meant = DemoCompanies.withIsin(InstrumentMasterData.withIsinFromId(link.subject()));
        if (meant.isIndex() || meant.isin().isBlank()) return;
        boolean fromHere = meant.isin().equalsIgnoreCase(followed);
        followed = "";
        if (focus != null && focus.isin().equalsIgnoreCase(meant.isin())) return;
        focus = meant;
        if (fromHere && ofShare()) {
            say();
            return;
        }
        share = meant;
        if (choice.share()) {
            refresh(true);
            return;
        }
        say();
        // Its own cases may be the ones that are listed.
        table.selected().ifPresent(this::detail);
    }

    // ---- filling

    /** @param byUser whether the user asked for something else, and not only new figures came */
    private void refresh(boolean byUser) {
        if (closed) return;
        EvidenceStatus status = evidence.status();
        boolean results = status.hasResults();
        split.setVisible(results);
        empty.setVisible(!results);
        for (Node node : List.of(summary, state)) {
            node.setVisible(results);
            node.setManaged(results);
        }
        if (!results) {
            // How far the measurement is stands in the middle then.
            say();
            nothing(status);
            return;
        }
        state.show(status);
        boolean same = Objects.equals(figuresOf, status.measuredAt());
        if (!byUser && same && status.state() == EvidenceStatus.State.MEASURING && System.nanoTime() - filledAt < LEISURE) return;
        filledAt = System.nanoTime();
        if (!same || measured.isEmpty()) measured = measured();
        figuresOf = status.measuredAt();
        if (!Objects.equals(newestDay, status.newestDay())) {
            newestDay = status.newestDay();
            shareNow = null;
            finds.forget();
        }
        if (ofShare() && !read()) return;
        say();
        fill(byUser);
    }

    /** The markets there are figures of. */
    private Set<Situation.Market> measured() {
        Set<Situation.Market> found = EnumSet.noneOf(Situation.Market.class);
        for (Situation.Market market : Situation.Market.values()) {
            Situation there = new Situation(market, null, null);
            if (evidence.subjects().stream().anyMatch(subject -> evidence.report(subject.id(), there).isPresent())) found.add(market);
        }
        return found;
    }

    /** Shows on the drop-downs what is chosen and what can be. */
    private void say() {
        List<ChoiceMenu.Entry<String>> single = new ArrayList<>();
        if (share != null) single.add(entry(share));
        if (focus != null && focus != share) single.add(entry(focus));
        places.entries(single);
        for (Situation.Market market : Situation.Market.values()) {
            places.setAvailable(market.name(), market == Situation.Market.ANY || measured.contains(market), name(market), "noch nicht gemessen");
        }
        Situation now = situation();
        Situation.Phase present = evidence.phase(now.market());
        for (Situation.Trend trend : Situation.Trend.values()) trends.setAvailable(trend, !ofShare() || trend == now.trend(), name(trend), "die Aktie gibt es vor");
        for (Situation.Phase phase : Situation.Phase.values()) {
            phases.setAvailable(phase, !ofShare() || phase == now.phase(), name(phase) + (phase != Situation.Phase.ANY && phase == present ? " (gerade)" : ""), "die Aktie gibt es vor");
        }
        places.setWanted(ofShare() ? SHARE + share.isin() : choice.situation().market().name());
        trends.setWanted(now.trend());
        phases.setWanted(now.phase());
        held.setWanted(choice.days());
        kinds.setChosen(choice.families());
        table.recent(choice.recent() == 1 ? "dem letzten Handelstag" : "den letzten " + choice.recent() + " Handelstagen");
    }

    private ChoiceMenu.Entry<String> entry(Instrument one) {
        return new ChoiceMenu.Entry<>(SHARE + one.isin(), one.name(), given(one.isin()), "Nur die Signale, die diese Aktie gerade zeigt");
    }

    /** How many signals a share shows at the moment, behind its name; empty for one that is not measured. */
    private String given(String isin) {
        if (evidence.situation(isin).equals(Situation.ANY)) return "";
        long signals = evidence.signals(isin, choice.recent()).stream().map(SignalDay::subject).distinct().count();
        return signals == 0 ? "kein Signal" : signals == 1 ? "1 Signal" : signals + " Signale";
    }

    /** What the share gives at the moment; false while that is being looked up. */
    private boolean read() {
        String isin = share.isin();
        int recent = choice.recent();
        Situation there = evidence.situation(isin);
        if (!there.equals(Situation.ANY)) {
            shareNow = ShareNow.of(isin, recent, there, evidence.signals(isin, recent));
            return true;
        }
        if (shareNow != null && shareNow.isin().equals(isin) && shareNow.recent() == recent) return true;
        ShareReading.Reader reader = services.find(ShareReading.Reader.class).orElse(null);
        if (reader == null) {
            shareNow = new ShareNow(isin, recent, Situation.ANY, Map.of(), "Diese Aktie ist nicht gemessen.");
            return true;
        }
        shareNow = null;
        say();
        none.loading("Die Kurse von " + share.name() + " werden durchsucht").reason("").action(null, null);
        table.show(List.of(), true);
        detail.setVisible(false);
        worker.execute(() -> {
            ShareNow found;
            try {
                ShareReading reading = reader.read(isin, recent);
                found = ShareNow.of(isin, recent, reading.situation(), reading.signals());
            } catch (IllegalArgumentException told) {
                found = new ShareNow(isin, recent, Situation.ANY, Map.of(), told.getMessage());
            } catch (Exception failure) {
                found = new ShareNow(isin, recent, Situation.ANY, Map.of(), "Die Kurse dieser Aktie sind gerade nicht zu haben.");
            }
            ShareNow now = found;
            Platform.runLater(() -> {
                if (closed || share == null || !share.isin().equals(isin) || choice.recent() != recent) return;
                shareNow = now;
                refresh(true);
            });
        });
        return false;
    }

    private void fill(boolean byUser) {
        EvidenceRanking ranking = ofShare() ? EvidenceRanking.given(evidence, shareNow.signals().keySet(), situation(), choice.days(), choice.families())
                : EvidenceRanking.of(evidence, situation(), choice.days(), choice.families());
        summary.setText(EvidenceText.number(ranking.count(Verdict.BETTER)) + " besser, " + EvidenceText.number(ranking.count(Verdict.WORSE)) + " schlechter, "
                + EvidenceText.number(ranking.count(Verdict.NO_DIFFERENCE) + ranking.count(Verdict.TOO_FEW)) + " weder noch");
        summary.setTooltip(MeasureState.tip(summary.getText() + ".\n\n" + MEASURABLE + EvidenceText.LIMITS));
        String text = search.getText() == null ? "" : search.getText().strip();
        table.show(lines(ranking, text), byUser);
        if (table.view().getItems().isEmpty()) {
            placeholder(ranking, text);
            // A word nobody knows is no reason to take away what is being read.
            detail.setVisible(detailed != null && !ranking.rows().isEmpty());
            return;
        }
        HitRateLine line = wanted();
        table.select(line.id());
        if (!inView) table.reveal();
        inView = true;
        detail(line);
    }

    /**
     * The line of the signal the user turned to last. The first one, in the usual order the best, as long as he has not
     * turned to any or the list does not hold it; as soon as it does the signal is back.
     */
    private HitRateLine wanted() {
        List<HitRateLine> lines = table.view().getItems();
        String signal = memory.get(SIGNAL).orElse("");
        return lines.stream().filter(line -> line.id().equals(signal)).findFirst().orElseGet(lines::getFirst);
    }

    private List<HitRateLine> lines(EvidenceRanking ranking, String text) {
        Map<String, List<SignalDay>> showing = evidence.showing(situation(), choice.recent());
        Set<String> found = text.isEmpty() ? null : found(text);
        boolean warrants = EvidenceCard.warrants(services);
        List<HitRateLine> lines = new ArrayList<>();
        for (int i = 0; i < ranking.rows().size(); i++) {
            EvidenceRanking.Row row = ranking.rows().get(i);
            String id = row.subject().id();
            if (found == null || found.contains(id)) {
                lines.add(new HitRateLine(i, row, warrants, showing.getOrDefault(id, List.of()).size(), ofShare() ? shareNow.signals().get(id) : null));
            }
        }
        return lines;
    }

    /** The signals that are meant, and those with these very letters in their name or kind, so that every further letter only narrows the list. */
    private Set<String> found(String text) {
        String letters = text.toLowerCase(Locale.GERMAN);
        Set<String> found = EvidenceSearch.find(evidence.subjects(), text).stream().map(EvidenceSubject::id).collect(Collectors.toCollection(HashSet::new));
        for (EvidenceSubject subject : evidence.subjects()) {
            if ((subject.label() + " " + subject.family().label()).toLowerCase(Locale.GERMAN).contains(letters)) found.add(subject.id());
        }
        return found;
    }

    /** What stands in the table when nothing fits. */
    private void placeholder(EvidenceRanking ranking, String text) {
        none.reason("");
        if (!ranking.rows().isEmpty() && !text.isEmpty()) {
            none.show(Icons.SEARCH, "Kein Signal heißt hier „" + text + "“.").action("Alle zeigen", () -> search.setText(""));
        } else if (ofShare() && (!shareNow.problem().isEmpty() || choice.families().isEmpty() || shareNow.signals().isEmpty())) {
            none.show(Icons.TARGET, !shareNow.problem().isEmpty() ? shareNow.problem() : share.name() + " hat " + SignalShares.within(choice.recent()) + " kein Signal gezeigt.")
                    .action("Alle Signale zeigen", () -> choose(choice.of(choice.situation())));
        } else {
            none.show(Icons.TARGET, "Kein Signal passt zu dieser Auswahl.").action("Alle Arten zeigen", () -> choose(choice.of(Set.of())));
        }
    }

    /** Before the first measurement: what the program is doing and what it waits for. */
    private void nothing(EvidenceStatus status) {
        switch (status.state()) {
            case MEASURING -> empty.loading("Die Trefferquoten werden gemessen" + (status.total() > 0 ? ": " + EvidenceText.number(status.done()) + " von "
                    + EvidenceText.number(status.total()) + " Aktien" : "")).reason("").action("Anhalten", evidence::pause);
            case WAITING, READY -> {
                if (status.message().isEmpty() && Offline.is(bank)) Offline.show(empty, bank, PanelKind.HIT_RATES.label());
                else empty.show(Icons.FLASK, status.message().isEmpty() ? EvidenceCard.NOT_YET : status.message()).reason("").action(null, null);
            }
            case PAUSED -> empty.show(Icons.PAUSE, status.message().isEmpty() ? "Die Messung ist angehalten." : status.message()).reason("").action("Fortsetzen", evidence::resume);
        }
    }

    private void detail(HitRateLine line) {
        Situation there = line.row().report().map(EvidenceReport::situation).orElse(situation());
        Detail next = new Detail(line.row(), there, choice.days());
        if (!next.equals(detailed)) card.show(line.row(), there, choice.days());
        detailed = next;
        detail.setVisible(true);
        // A share has given a signal a few times at most: where only its signals are listed every case of it counts.
        Situation own = ofShare() ? Situation.ANY : new Situation(null, choice.situation().trend(), choice.situation().phase());
        finds.show(new SignalFinds.About(line.signal(), situation(), choice.recent(), there, choice.days(), figuresOf, ofShare() ? share : focus, own));
    }

    /** What became of a signal case by case; on a worker. */
    private PastCases past(SignalCases.Wish wish) throws Exception {
        ShareReading.Reader reader = wish.one() ? services.find(ShareReading.Reader.class).orElse(null) : null;
        return reader != null ? reader.past(wish.isin(), wish.signal().id(), wish.situation(), wish.days())
                : evidence.past(wish.signal().id(), wish.situation(), wish.isin(), wish.days());
    }

    // ---- one signal

    private void turnTo(HitRateLine line) {
        memory.put(SIGNAL, line.id());
        detail(line);
    }

    private ContextMenu menu(HitRateLine line) {
        table.select(line.id());
        turnTo(line);
        List<MenuItem> items = new ArrayList<>();
        items.add(item("Berater fragen", card::ask));
        EvidenceCard.question(line.signal()).ifPresent(items::add);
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

    @Override public void close() {
        closed = true;
        finds.close();
        card.close();
        subscriptions.forEach(Subscription::close);
    }
}
