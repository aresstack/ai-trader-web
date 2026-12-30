package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.AnswerText;
import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.finder.FittingProducts.State;
import com.aresstack.aitrader.application.finder.Opinion;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.statistics.SecurityStatistics;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.finder.ProductNames;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.finder.Compared.Wanted;
import demo.ui.fx.research.finder.FinderDesk.Held;
import demo.ui.fx.research.finder.PayoffChart.Level;
import demo.ui.fx.research.finder.TargetChart.Close;
import demo.ui.fx.research.finder.TargetChart.Mark;
import demo.ui.fx.research.finder.TargetChart.Picture;
import demo.ui.fx.research.product.ProductView;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The search for a warrant or certificate by what the user expects of a share. It is filled as soon as a share is
 * there: with the move the price often makes in the time the user usually holds a position, and the products that gain
 * most from it for the risk he allows himself. He changes the sentence at the top or drags the target in the chart,
 * and the products follow.
 */
public final class ProductFinderView extends BorderPane implements AutoCloseable {
    /** The user goes through his watchlist with the arrow keys; only where he stays something is asked. */
    private static final Duration SHARE_PAUSE = Duration.millis(450), WORD_PAUSE = Duration.millis(200);
    /** An older answer is asked for again as soon as the user turns to the window. */
    private static final java.time.Duration FRESH = java.time.Duration.ofMinutes(5);
    /** From this width on the chart stands beside the list, from this height on otherwise above it. */
    static final double BESIDE = 760, ABOVE = 520;
    /** With so much room the payoff picture stands below the list and all the figures beside it. */
    private static final double ROOMY_WIDTH = 1000, ROOMY_HEIGHT = 660;
    /** From these heights on picture and figures are in view, beside the list and in a narrow window below it. */
    private static final double PICTURE_BESIDE = 400, FIGURES_BELOW = 620, PICTURE_BELOW = 760, FIGURES_LAST = 930;
    private static final double LOW = 330;
    /** What stands in no place opens as wide as this. */
    private static final double APART_WIDTH = 460;
    private static final String KEEP = "Im Auszahlungsbild behalten", LET_GO = "Aus dem Auszahlungsbild nehmen";
    private static final String FULL = "Mehr als fünf Produkte passen nicht in ein Bild. Nimm erst eines heraus.";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY), DAY_AND_TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm", Locale.GERMANY);

    private final FinderKind window;
    private final FinderDesk desk;
    private final HandOver hand;
    private final ReadOnlyStringWrapper title;
    private final ExpectationBar bar;
    private final ProductTable table;
    private final ProductPane chosen;
    private final TargetChart chart;
    private final PayoffView payoff;
    private final ProductFigures figures = new ProductFigures();
    private final FinderPresentation presentation;
    private final EmptyState empty = new EmptyState(Icons.SEARCH, "");
    private final VBox nothing = new VBox(8, empty);
    private final StackPane list = new StackPane();
    private final HBox middle = new HBox();
    private final VBox left = new VBox(), right = new VBox();
    private final PauseTransition soon = new PauseTransition(SHARE_PAUSE);
    private final Popup popup = new Popup();
    private final StackPane popupChart = new StackPane();
    private final VBox apart = new VBox(6);
    private final Companion more = new Companion(this, apart);
    private final Subscription changes, links;

    private Instrument selected, share;
    private Request asked;
    private Result result;
    /** What the list shows: the result, or while the target is dragged what is known about the products there. */
    private Result shown;
    /** The product in the foreground of the picture and its colour there. */
    private String front = "";
    private int frontSlot;
    /** What the user had said when the result was asked for. */
    private Opinion heardFor;
    private List<Close> closes = List.of();
    private String closesFor = "";
    private double volatility;
    private Subscription running = () -> { };
    private long asks, look;
    private boolean searching, looking, waiting, closed;
    private Opinion next;
    private ProductView asking;
    private Node search;
    private Runnable shareChanged = () -> { };

    public ProductFinderView(FinderKind window, FinderDesk desk, FxWorkspace workspace, String panelId) {
        this.window = window;
        this.desk = desk;
        hand = new HandOver(desk, workspace, this::problem);
        title = new ReadOnlyStringWrapper(window.label());
        getStyleClass().add("finder");
        setId("finder-" + panelId);
        chart = new TargetChart(new TargetChart.Aim() {
            @Override public void target(BigDecimal price, int days, boolean done) {
                Opinion opinion = desk.opinion(share).aimingAt(Opinion.Level.at(price), price()).withDays(days);
                aimed(opinion, done);
            }

            @Override public void stop(BigDecimal price, boolean done) {
                aimed(desk.opinion(share).withStop(Opinion.Level.at(price)), done);
            }
        });
        bar = new ExpectationBar(window, desk, new ExpectationBar.Wishes() {
            @Override public void expect(Opinion opinion) {
                if (share != null) desk.say(share, opinion);
            }

            @Override public void look(Kinds other) {
                desk.kinds(window, share, other);
            }

            @Override public void issuer(String name) {
                desk.issuer(name);
            }

            @Override public void everything() {
                if (share != null) desk.endErrand(share);
            }

            @Override public void chart(Node below) {
                openChart(below);
            }
        });
        table = new ProductTable("product-finder-" + window.name().toLowerCase(Locale.ROOT));
        chosen = new ProductPane(hand, this::openMore);
        payoff = new PayoffView(desk.context().worker(), analysis());
        payoff.setOnFigures(figures::show);
        payoff.setOnPick(table::choose);
        payoff.setOnRelease(key -> {
            if (share != null) desk.letGo(share, key);
        });
        presentation = new FinderPresentation(this);
        table.setRings(this::ring);
        table.setOnSelected(this::choose);
        menu();
        nothing.setAlignment(javafx.geometry.Pos.CENTER);
        nothing.setMinSize(0, 0);
        list.getChildren().addAll(table, nothing);
        list.setMinSize(0, 0);
        VBox.setVgrow(list, Priority.ALWAYS);
        left.setMinSize(0, 0);
        right.setMinSize(0, 0);
        right.getStyleClass().add("beside");
        HBox.setHgrow(left, Priority.ALWAYS);
        VBox.setVgrow(chart, Priority.SOMETIMES);
        VBox.setVgrow(payoff, Priority.ALWAYS);
        middle.getChildren().addAll(left, right);
        middle.setMinSize(0, 0);
        setTop(bar);
        setCenter(middle);
        popupChart.getStyleClass().addAll("search-popup", "finder", "finder-chart-popup");
        popup.getContent().add(popupChart);
        apart.getStyleClass().addAll("search-popup", "finder", "finder-more-popup");
        popup.setAutoHide(true);
        popup.setHideOnEscape(true);
        soon.setOnFinished(event -> ask());
        widthProperty().addListener((observable, before, now) -> arrange());
        heightProperty().addListener((observable, before, now) -> arrange());
        sceneProperty().addListener((observable, before, scene) -> {
            if (scene != null && waiting) ask();
        });
        addEventFilter(javafx.scene.input.MouseEvent.MOUSE_ENTERED, event -> refreshWhenOld());
        changes = desk.onChange(this::changed);
        links = desk.links().onChange(link -> Platform.runLater(() -> linked(link)));
        chart.setMinWidth(0);
        arrange();
        withoutShare();
        words();
    }

    /** What a share is chosen with while the window has none. */
    public void offer(Node field) {
        search = field;
        if (share == null && selected == null) withoutShare();
    }

    /** Told whenever the window is about another share, and when it has to ask for one. */
    public void setOnShare(Runnable listener) {
        shareChanged = listener;
    }

    /** Whether the user has to say first which share a product belongs to. */
    public boolean asksForShare() {
        return asking != null;
    }

    private void withoutShare() {
        nothing("Zu welcher Aktie suchst du ein Produkt?");
        if (search != null) nothing.getChildren().setAll(empty, search);
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    // ── The share ───────────────────────────────────────────────

    /** The security the window is about; for a product it looks for others on the same underlying. */
    public void follow(Instrument instrument) {
        selected = instrument;
        if (instrument == null) {
            share(null);
            return;
        }
        linked(desk.links().focus(instrument));
    }

    /** What moves the product shown elsewhere has become known. */
    private void linked(ProductLink link) {
        if (closed || selected == null || !InstrumentRef.of(link.instrument()).sameInstrument(InstrumentRef.of(selected))) return;
        if (!link.product() || link.known()) {
            share(link.subject());
            return;
        }
        // What was there before stays until it is clear what the product belongs to.
        if (link.state() == ProductLink.State.SEARCHING) {
            if (share == null) loading("Der Basiswert von " + selected.name() + " wird gesucht …");
            return;
        }
        share(null);
        ask(link);
    }

    /** Nobody knows the underlying: the user says it once, and the whole program knows it from then on. */
    private void ask(ProductLink link) {
        nothing("Zu welcher Aktie gehört " + selected.name() + "?");
        ProductView question = ProductView.of(desk.context().research(), ProductView.Size.SMALL);
        question.setMaxWidth(360);
        question.show(link.instrument());
        asking = question;
        nothing.getChildren().setAll(empty, question);
        shareChanged.run();
    }

    /** The question for the underlying is over. */
    private void answered() {
        if (asking != null) asking.close();
        asking = null;
    }

    private void share(Instrument next) {
        if (next != null && share != null && InstrumentRef.of(next).sameInstrument(InstrumentRef.of(share))) {
            share = next;
            return;
        }
        boolean first = share == null;
        share = next;
        title.set(next == null ? window.label() : window.label() + " – " + next.name());
        asks++;
        running.close();
        running = () -> { };
        asked = null;
        result = null;
        shown = null;
        front = "";
        closes = List.of();
        closesFor = "";
        volatility = 0;
        table.clear();
        table.judge(null);
        chosen.clear();
        chart.show((Picture) null);
        payoff.show(null);
        popup.hide();
        more.hide();
        words();
        if (next == null) {
            soon.stop();
            withoutShare();
            bar.state(false, "", "");
        } else if (!comeBack()) {
            loading("Passende Produkte werden gesucht …");
            if (first) ask();
            else later(SHARE_PAUSE);
        }
        shareChanged.run();
    }

    /** What was found for this share before is there at once; only when it is old it is asked for again. */
    private boolean comeBack() {
        Request request = desk.request(share, kinds());
        Result before = request.families().isEmpty() ? null : desk.remembered(request).orElse(null);
        if (before == null) return false;
        asked = request;
        heard(before);
        if (!old(before)) return true;
        asked = null;
        later(SHARE_PAUSE);
        return true;
    }

    private void later(Duration pause) {
        soon.setDuration(pause);
        soon.playFromStart();
    }

    /** What the products are about; null while the window has none. */
    public Instrument share() {
        return share;
    }

    // ── Asking ──────────────────────────────────────────────────

    /** Something the search consists of is different: here, in the other finder window or in "Mein Handel". */
    private void changed() {
        if (closed) return;
        words();
        if (share == null) return;
        compare();
        later(WORD_PAUSE);
    }

    /** The search again although nothing has changed, because the prices are to be new. */
    public void refresh() {
        asked = null;
        if (share != null) ask();
    }

    private void refreshWhenOld() {
        if (result != null && result.finished() && share != null && !searching && old(result)) refresh();
    }

    private boolean old(Result answer) {
        return answer.at() != null && answer.at().plus(FRESH).isBefore(desk.clock().instant());
    }

    private void ask() {
        soon.stop();
        if (closed || share == null) return;
        // A window nobody sees asks when it is seen.
        waiting = getScene() == null;
        if (waiting) return;
        Kinds kinds = kinds();
        Request request = desk.request(share, kinds);
        if (request.families().isEmpty()) {
            running.close();
            asks++;
            asked = null;
            result = null;
            shown = null;
            table.clear();
            chosen.clear();
            payoff.show(null);
            nothing(kinds.refusal(request.view(), share.isIndex()).orElse("Dafür gibt es nichts Passendes."));
            empty.action("Alle Arten", () -> bar.pick(Kinds.offered(window).getLast()));
            bar.state(false, "", "");
            return;
        }
        if (request.equals(asked)) return;
        asked = request;
        next = null;
        running.close();
        long wanted = ++asks;
        searching = true;
        bar.state(true, "", "Passende Produkte werden gesucht");
        running = desk.products().search(request, answer -> Platform.runLater(() -> {
            if (!closed && wanted == asks) heard(answer);
        }));
    }

    private Kinds kinds() {
        return desk.kinds(window, share);
    }

    private void heard(Result answer) {
        heardFor = answer.request().opinion();
        searching = !answer.finished();
        if (answer.expectation() != null && !answer.request().currency().isEmpty()) {
            desk.settle(share, answer.expectation());
            heardFor = desk.opinion(share);
            asked = desk.request(share, kinds());
        }
        if (answer.state() == State.DONE) desk.remember(desk.request(share, kinds()), answer);
        boolean something = answer.products().values().stream().anyMatch(products -> !products.isEmpty());
        // While the search is under way what was there stays, until there is something new to show.
        if (answer.expectation() != null && (something || answer.finished() || result == null)) show(answer);
        else if (answer.state() == State.FAILED && result == null) {
            nothing(answer.message().isEmpty() ? "Die Suche hat nicht geklappt." : answer.message());
            empty.show(Icons.ALERT, empty.text()).action("Erneut suchen", this::refresh);
        }
        state(answer);
        bar.issuers(desk.products().issuers(), desk.issuer());
    }

    private void state(Result answer) {
        if (!answer.finished()) {
            bar.state(true, answer.total() > 0 ? answer.done() + " von " + answer.total() : "", answer.message().isEmpty() ? "Passende Produkte werden gesucht" : answer.message());
            return;
        }
        if (answer.state() == State.FAILED) {
            bar.state(false, "Nicht aktuell", answer.message());
            return;
        }
        Instant at = answer.at() == null ? desk.clock().instant() : answer.at();
        bar.state(false, (at.atZone(desk.clock().getZone()).toLocalDate().equals(desk.today()) ? TIME : DAY_AND_TIME).format(at.atZone(desk.clock().getZone())), "Stand der Preise. Die Suche läuft von selbst wieder, sobald sie älter als fünf Minuten sind." + (answer.message().isEmpty() ? "" : "\n" + answer.message()));
    }

    // ── Showing ─────────────────────────────────────────────────

    private void show(Result answer) {
        result = answer;
        shown = answer;
        boolean something = answer.products().values().stream().anyMatch(products -> !products.isEmpty());
        words();
        if (something) {
            nothing.setVisible(false);
            table.setVisible(true);
            table.show(answer, desk.today());
        } else if (answer.finished()) {
            table.clear();
            chosen.clear();
            String reasons = String.join("\n", answer.gaps().stream().map(gap -> gap.family().plural() + ": " + gap.reason()).distinct().toList());
            nothing(answer.message().isEmpty() ? answer.gaps().size() == 1 ? answer.gaps().getFirst().reason() : "Zu dieser Erwartung ist nichts Passendes zu finden." : answer.message());
            empty.reason(reasons);
            if (!desk.issuer().isEmpty()) empty.action("Alle Emittenten", () -> desk.issuer(""));
            else empty.action("Erneut suchen", this::refresh);
        } else if (!table.isVisible() || table.getRoot().getChildren().isEmpty()) {
            loading("Passende Produkte werden gesucht …");
        }
        background(answer);
        draw();
        compare();
    }

    /** The sentence at the top: what the user said and what came of it. */
    private void words() {
        Opinion opinion = next != null ? next : share == null ? null : desk.opinion(share);
        boolean fits = result != null && opinion != null && next == null && opinion.equals(heardFor);
        bar.setDisable(share == null);
        bar.show(opinion == null ? Opinion.usual(com.aresstack.aitrader.domain.trading.derivative.Expectation.View.RISES) : opinion,
                fits || next != null && result != null ? result.expectation() : null, price(), result == null ? "" : result.unit());
        bar.errand(share == null ? null : desk.errand(share));
        bar.look(kinds(), opinion == null ? com.aresstack.aitrader.domain.trading.derivative.Expectation.View.RISES : opinion.view(), share != null && share.isIndex());
        bar.issuers(desk.products().issuers(), desk.issuer());
    }

    BigDecimal price() {
        return result == null || result.inputs() == null ? null : result.inputs().underlyingPrice().value();
    }

    private void nothing(String text) {
        answered();
        nothing.getChildren().setAll(empty);
        empty.show(Icons.SEARCH, text).reason(null).action(null, null);
        nothing.setVisible(true);
        table.setVisible(false);
    }

    private void loading(String text) {
        answered();
        nothing.getChildren().setAll(empty);
        empty.loading(text).reason(null).action(null, null);
        nothing.setVisible(true);
        table.setVisible(false);
    }

    private void problem(String text) {
        bar.state(false, text, "");
    }

    private void choose(ProductRow row) {
        if (share == null || shown == null) return;
        chosen.show(row, share, AnswerText.of(shown, desk.today()).orElse(null));
        if (row.product() != null) hand.prepare(row.product(), share);
        draw();
        compare();
    }

    // ── The picture of gain and loss ────────────────────────────

    /** The chosen product, those the user keeps there, and the share itself. */
    private void compare() {
        if (share == null || shown == null || shown.expectation() == null || shown.inputs() == null) {
            payoff.show(null);
            return;
        }
        ProductRow row = table.selectedRow().filter(each -> each.product() != null).orElse(null);
        String key = row != null && row.buyable() ? row.key() : "";
        List<Held> held = desk.held(share);
        front(key, held);
        List<Wanted> wanted = new ArrayList<>();
        if (!key.isEmpty()) wanted.add(new Wanted(key, name(row.product()), frontSlot, true, held.stream().anyMatch(each -> each.key().equals(key)), row.product().answer(), true));
        for (Held each : held) {
            if (each.key().equals(key)) continue;
            Optional<FittingProduct> now = shown.all().stream().filter(product -> product.product().key().equals(each.key())).findFirst();
            wanted.add(new Wanted(each.key(), name(each.product()), each.slot(), false, true, now.orElse(each.product()).answer(), now.isPresent()));
        }
        if (shown.share() != null) {
            wanted.add(new Wanted(ProductFamily.SHARE.name(), share.isIndex() ? "Der Index selbst" : "Die Aktie selbst", Compared.SHARE, row != null && !row.buyable(), false, shown.share().answer(), true));
        }
        payoff.show(new PayoffView.Subject(wanted, shown.expectation(), shown.inputs(), shown.unit(), share.isIndex() ? "Index" : "Aktie", levels(row), desk.today()));
        table.ringsChanged();
    }

    private static String name(FittingProduct product) {
        return ProductNames.brief(product.answer().terms()).whole();
    }

    /** The product in the foreground has a colour too: its own when it stays in the picture, otherwise the first free one. */
    private void front(String key, List<Held> held) {
        Optional<Held> own = held.stream().filter(each -> each.key().equals(key)).findFirst();
        if (own.isPresent()) frontSlot = own.get().slot();
        else if (!key.equals(front) || held.stream().anyMatch(each -> each.slot() == frontSlot)) frontSlot = desk.freeSlot(share, -1);
        front = key;
    }

    private List<Level> levels(ProductRow row) {
        double now = shown.inputs().underlyingPrice().value().doubleValue(), target = shown.expectation().target().doubleValue();
        boolean moves = Math.abs(target / now - 1) > 0.002;
        List<Level> levels = new ArrayList<>();
        levels.add(new Level("now", moves ? "heute" : "heute und Ziel", now));
        if (moves) levels.add(new Level("target", "Ziel", target));
        if (shown.expectation().stop() != null) levels.add(new Level("stop", "Stopp", shown.expectation().stop().doubleValue()));
        marks(row).stream().filter(Mark::end).forEach(mark -> levels.add(new Level("barrier", mark.name(), mark.price().doubleValue())));
        return levels;
    }

    /** The ring behind a product in the list: it stays in the picture, or it is there only while it is chosen. */
    private ProductTable.Ring ring(ProductRow row) {
        if (share == null || !row.buyable()) return null;
        Optional<Held> held = kept(row);
        return new ProductTable.Ring(held.map(Held::slot).orElse(row.key().equals(front) ? frontSlot : -1), held.isPresent(), full(row) ? FULL : "", () -> keep(row));
    }

    private Optional<Held> kept(ProductRow row) {
        return share == null ? Optional.empty() : desk.held(share).stream().filter(each -> each.key().equals(row.key())).findFirst();
    }

    /** Whether there is no colour left for this product. */
    private boolean full(ProductRow row) {
        return kept(row).isEmpty() && !desk.roomToHold(share);
    }

    /** Keeps a product in the picture, or takes it out again. */
    private void keep(ProductRow row) {
        if (share == null || !row.buyable() || full(row)) return;
        if (kept(row).isPresent()) {
            desk.letGo(share, row.key());
            return;
        }
        desk.hold(share, row.product(), row.key().equals(front) ? frontSlot : desk.freeSlot(share, front.isEmpty() ? -1 : frontSlot));
        // Whoever keeps a product in the picture wants to see it.
        reveal();
    }

    // ── The chart ───────────────────────────────────────────────

    /** The course so far and the usual fluctuation, once for every share. */
    private void background(Result answer) {
        String key = share.id() + "|" + answer.unit();
        if (key.equals(closesFor) || answer.unit().isEmpty()) return;
        closesFor = key;
        Instrument about = share;
        desk.closes().of(about, answer.unit(), read -> {
            if (closed || !key.equals(closesFor)) return;
            closes = read;
            draw();
        });
        SecurityStatistics statistics = desk.context().research().findOr(SecurityStatistics.class, SecurityStatistics.none());
        desk.context().worker().execute(() -> {
            Optional<VolatilityProfile> profile = Optional.empty();
            try {
                // Reads the days of a share nobody has looked at yet, so that there is something to compare with.
                if (!about.isin().isBlank() && statistics.home(about.isin()).isEmpty()) {
                    desk.context().research().find(DailyHistory.class).ifPresent(history -> ShareCloses.market(answer.currency()).ifPresent(market -> history.series(about.isin(), about.name(), market, 300)));
                }
                profile = about.isin().isBlank() ? Optional.empty() : statistics.volatility(about.isin());
            } catch (RuntimeException unavailable) {
                // Without the past the list does not judge the prices.
            }
            VolatilityProfile known = profile.orElse(null);
            Platform.runLater(() -> {
                if (!closed && key.equals(closesFor)) table.judge(known);
            });
        });
    }

    private void draw() {
        BigDecimal now = price();
        if (result == null || result.expectation() == null || now == null) {
            chart.show((Picture) null);
            return;
        }
        BigDecimal yearly = result.inputs().volatility().value();
        volatility = yearly == null ? 0 : yearly.doubleValue();
        chart.show(new Picture(closes, now, result.expectation(), volatility, marks(table.selectedRow().orElse(null)), result.unit(), desk.today()));
    }

    /** The levels that decide about a product. */
    private static List<Mark> marks(ProductRow row) {
        if (row == null || !row.buyable()) return List.of();
        DerivativeTerms terms = row.product().answer().terms();
        List<Mark> marks = new ArrayList<>();
        boolean leveraged = terms.type() == ProductType.TURBO_LONG || terms.type() == ProductType.TURBO_SHORT;
        if (terms.barrier() != null) marks.add(new Mark("barrier", leveraged ? "Knock-out" : "Barriere", terms.barrier(), true));
        if (terms.strike() != null && !(leveraged && terms.barrier() != null) && row.family() != ProductFamily.FACTOR) marks.add(new Mark("strike", "Basispreis", terms.strike(), false));
        if (terms.cap() != null && (terms.strike() == null || terms.cap().compareTo(terms.strike()) != 0)) marks.add(new Mark("cap", "Obergrenze", terms.cap(), false));
        return marks;
    }

    /** While the target is dragged the answers follow from what is known already; the search goes out when it is let go. */
    private void aimed(Opinion opinion, boolean done) {
        if (share == null || result == null) return;
        if (done) {
            next = null;
            look++;
            desk.say(share, opinion);
            return;
        }
        next = opinion;
        bar.dragging(opinion, price(), result.unit(), desk.today());
        if (looking) return;
        look(opinion);
    }

    private void look(Opinion opinion) {
        looking = true;
        long wanted = ++look;
        Request request = desk.request(share, opinion, kinds());
        desk.context().worker().execute(() -> {
            Optional<Result> known;
            try {
                known = desk.products().known(request);
            } catch (RuntimeException unknown) {
                known = Optional.empty();
            }
            Result answer = known.orElse(null);
            Platform.runLater(() -> {
                looking = false;
                if (closed || share == null) return;
                if (answer != null && wanted == look && answer.expectation() != null && next != null) {
                    shown = answer;
                    table.setVisible(true);
                    nothing.setVisible(false);
                    table.show(answer, desk.today());
                }
                // The mouse has gone on meanwhile.
                if (next != null && !next.equals(opinion)) look(next);
            });
        });
    }

    private void openChart(Node below) {
        if (popup.isShowing()) {
            popup.hide();
            return;
        }
        if (below.getScene() == null || result == null) return;
        chart.setPrefSize(400, 230);
        popupChart.getChildren().setAll(chart);
        Ui.showUnder(popup, below, 412, 242);
    }

    /** Picture and figures of the chosen product where the window has no room for them: they stand beside it while the user goes on. */
    private void openMore(Node button) {
        if (more.isShowing()) {
            more.hide();
            return;
        }
        if (shown == null) return;
        apart.setPrefWidth(APART_WIDTH);
        apart.applyCss();
        more.show(button, APART_WIDTH, apart.prefHeight(APART_WIDTH));
    }

    /**
     * Every part stands where there is room for it. The list and the chosen product in words are always there; the
     * chart of the target, the picture of gain and loss and the figures stand beside or below them, and what has no
     * place opens from a button.
     */
    private void arrange() {
        double width = getWidth(), height = getHeight();
        boolean beside = width >= BESIDE, above = !beside && height >= ABOVE, roomy = width >= ROOMY_WIDTH && height >= ROOMY_HEIGHT;
        boolean pictureBeside = beside && !roomy && height >= PICTURE_BESIDE, pictureBelow = roomy || !beside && height >= PICTURE_BELOW;
        boolean figuresBelow = !roomy && height >= (beside ? FIGURES_BELOW : FIGURES_LAST);
        List<Node> first = new ArrayList<>(), second = new ArrayList<>(), rest = new ArrayList<>();
        if (above) first.add(chart);
        first.addAll(List.of(list, chosen));
        if (pictureBelow) first.add(payoff);
        if (figuresBelow) first.add(figures);
        if (beside) second.add(chart);
        if (pictureBeside) second.add(payoff);
        if (roomy) second.add(figures);
        for (Node part : List.of(payoff, figures)) if (!first.contains(part) && !second.contains(part)) rest.add(part);

        list.setMinHeight(roomy ? Math.round(height * 0.40) : 0);
        list.setPrefHeight(roomy ? list.getMinHeight() : Region.USE_COMPUTED_SIZE);
        list.setMaxHeight(roomy ? list.getMinHeight() : Double.MAX_VALUE);
        chart.setMinHeight(beside || above ? 90 : 0);
        chart.setPrefHeight(Math.round(roomy ? height * 0.42 : beside ? pictureBeside ? height * 0.36 : 170 : Math.min(220, height * 0.3)));
        payoff.setPrefHeight(pictureBelow && !roomy ? Math.round(height * 0.3) : Region.USE_COMPUTED_SIZE);
        right.setPrefWidth(Math.round(Math.min(440, Math.max(270, width * 0.34))));
        right.setMinWidth(right.getPrefWidth());
        right.setMaxWidth(right.getPrefWidth());
        VBox.setVgrow(chart, beside && !pictureBeside && !roomy ? Priority.ALWAYS : Priority.NEVER);
        VBox.setVgrow(payoff, pictureBelow && !roomy ? Priority.NEVER : Priority.ALWAYS);

        // Whatever moves is taken out of its old place before it comes to the new one.
        settle(left, first);
        settle(right, second);
        settle(apart, rest);
        right.setVisible(beside);
        right.setManaged(beside);
        if (rest.isEmpty()) more.hide();
        if (beside || above) popup.hide();
        chosen.low(height < LOW);
        chosen.offerMore(!rest.isEmpty());
        bar.low(height > 0 && height < LOW);
        bar.offerChart(!beside && !above);
    }

    private static void settle(javafx.scene.layout.Pane place, List<Node> parts) {
        if (!place.getChildren().equals(parts)) place.getChildren().setAll(parts);
    }

    // ── What can be done with a product ─────────────────────────

    private void menu() {
        ContextMenu menu = new ContextMenu();
        MenuItem open = new MenuItem("Chart öffnen"), page = new MenuItem("Seite bei comdirect öffnen");
        open.setOnAction(event -> onProduct(product -> hand.chart(product.product(), share)));
        page.setOnAction(event -> onProduct(product -> hand.page(product.product())));
        MenuItem buy = new MenuItem("Kaufen …"), practise = new MenuItem("Üben …"), keep = new MenuItem(KEEP);
        keep.setId("finder-keep");
        keep.setOnAction(event -> onProduct(this::keep));
        buy.setOnAction(event -> onProduct(product -> hand.order(product.product(), share)));
        practise.setOnAction(event -> onProduct(product -> hand.practise(product.product(), share)));
        menu.getItems().addAll(practise, buy, open, keep, InstrumentActions.place(), page);
        menu.addEventHandler(javafx.stage.WindowEvent.WINDOW_SHOWING, event -> {
            ProductRow row = table.selectedRow().orElse(null);
            boolean there = row != null && row.product() != null, online = there && hand.online();
            for (MenuItem item : List.of(open, buy, practise)) item.setDisable(!online);
            practise.setVisible(hand.practice());
            page.setDisable(!there || row.product().page().isBlank());
            keep.setText(there && kept(row).isPresent() ? LET_GO : KEEP);
            keep.setDisable(!there || !row.buyable() || full(row));
        });
        InstrumentActions.attach(desk.context().research(), menu, () -> table.selectedRow().filter(row -> row.product() != null)
                .map(row -> new InstrumentActions.Target(hand.instrument(row.product(), share), null, null, window == FinderKind.WARRANTS ? PanelKind.WARRANTS : PanelKind.CERTIFICATES, table)));
        table.setContextMenu(menu);
        table.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && event.getButton() == javafx.scene.input.MouseButton.PRIMARY && event.getTarget() instanceof Node node && inRow(node)) onProduct(product -> hand.chart(product.product(), share));
        });
        InstrumentDrag.source(table, () -> table.selectedRow().filter(ProductRow::buyable)
                .map(row -> InstrumentTransfer.byId(row.product().product().key(), row.product().product().label())));
    }

    private static boolean inRow(Node node) {
        for (Node at = node; at != null; at = at.getParent()) if (at instanceof javafx.scene.control.TreeTableRow<?> row) return !row.isEmpty();
        return false;
    }

    private void onProduct(java.util.function.Consumer<ProductRow> action) {
        table.selectedRow().filter(row -> row.product() != null).ifPresent(action);
    }

    /** What the window's menu offers besides the common entries. */
    public List<MenuItem> options() {
        return List.of(table.layoutOfColumns().menu(), TraderProfilePane.menuItem(desk.context().research(), bar));
    }

    /** What is painted here, for the advisors. */
    public Presentable presentable() {
        return presentation;
    }

    /** What the list shows now; null before the first answer. */
    Result shown() {
        return shown;
    }

    LocalDate today() {
        return desk.today();
    }

    DerivativeAnalysis analysis() {
        return desk.context().trading().derivatives();
    }

    /** Brings picture and figures into view where the window has no room for them; gives whether it had to open them. */
    boolean reveal() {
        if (apart.getChildren().isEmpty() || more.isShowing()) return false;
        openMore(chosen.moreButton());
        return more.isShowing();
    }

    /** Closes what {@link #reveal} has opened. */
    void conceal() {
        more.hide();
    }

    // ── For tests ───────────────────────────────────────────────

    /** Whether the search has answered everything the user said. */
    boolean settled() {
        return share != null && !waiting && !searching && next == null && soon.getStatus() != javafx.animation.Animation.Status.RUNNING && asked != null && asked.equals(desk.request(share, kinds()));
    }

    Opinion opinion() {
        return desk.opinion(share);
    }

    TargetChart chart() {
        return chart;
    }

    ProductTable table() {
        return table;
    }

    ExpectationBar bar() {
        return bar;
    }

    ProductPane chosen() {
        return chosen;
    }

    PayoffView payoff() {
        return payoff;
    }

    ProductFigures figures() {
        return figures;
    }

    Popup more() {
        return more.popup();
    }

    @Override public void close() {
        chosen.close();
        closed = true;
        answered();
        soon.stop();
        running.close();
        changes.close();
        links.close();
        payoff.close();
        popup.hide();
        more.hide();
    }
}
