package demo.ui.fx.trading;

import com.aresstack.aitrader.analysis.drawing.ChanceRiskTool;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanBasis;
import com.aresstack.aitrader.application.trading.plan.PlanEditor;
import com.aresstack.aitrader.application.trading.plan.PlanHints;
import com.aresstack.aitrader.application.trading.plan.PlanIdea;
import com.aresstack.aitrader.application.trading.plan.PlanOutlook;
import com.aresstack.aitrader.application.trading.plan.PlanProduct;
import com.aresstack.aitrader.application.trading.plan.PlanProducts;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.ui.Terms;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * What a trade drawn in the chart comes to, on a small card beside its box: what is bought and for how much, what can be
 * lost and won. Proposals and figures are those of the trade plan ({@link PlanEditor}), which can take over from here, as
 * the practice account can. It says how much while the mouse still draws.
 *
 * <p>The prices are always those of the charted security, also when a warrant on it is bought. A chart that shows the
 * price of a warrant itself plans with that one alone. The trade is to last as long as the box is wide.
 */
public final class TradeCard implements CandleChart.Companion, AutoCloseable {
    private static final double WIDTH = 236;
    /** Height of the card with everything on it. */
    private static final double FULL = 190;
    /** Prices that move less than this part of themselves change nothing about which product fits. */
    private static final double NOTICEABLE = 0.003;
    private static final Duration SOON = Duration.millis(600), PRICE = Duration.seconds(15), QUIET = Duration.seconds(6);
    /** The past of a share is read anew after so many seconds. */
    private static final long LASTS = 600;
    /** So many products are enough to choose from here; the plan has them all. */
    private static final int MOST = 6;
    /** What the user wants to buy is kept with the drawing. */
    private static final String KIND = "kind", PRODUCT = "product", BETWEEN = "|";
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.GERMANY), DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY),
            DAY_AND_YEAR = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY);

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final CandleChart chart;
    private final Supplier<Instrument> charted;
    private final Supplier<Listing> venue;
    private final Supplier<Instrument> own;
    private final TradingDesk desk;
    private final PlanEditor editor;
    private final PlanProducts products;
    private final PlanDeeds deeds;
    private final Async reading;
    private final Async refreshing;
    private final Async converting;
    private final Subscription following;

    /** The drawing on the card; null while none is in hand. */
    private String drawing;
    private Drawing latest;
    private ChanceRiskTool.Levels levels;
    private ChanceRiskTool.Span span;
    /** Trading days between both ends of the box; 0 when they lie on one day. */
    private int days;
    /** What the basis was read for. */
    private Instrument security;
    private Listing listing;
    private PlanBasis basis;
    private long readAt;
    /** Whether the chart shows the price of a product itself. */
    private boolean itself;
    private PlanProducts.Offer offer;
    private Subscription searching;
    private int round;
    private PlanIdea.Prices searchedFor;
    private int searchedDays;
    /** Something the user asked for while the figures were still on their way. */
    private Runnable wanted;
    private String problem = "";
    private String said = "";
    private String words = "";
    /** How the number of pieces comes about. */
    private String counted = "";

    private final VBox card = new VBox();
    private final MenuButton what = new MenuButton();
    private final Label pieces = new Label();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final BigFigure risk = new BigFigure("trade-card-risk", "Risiko");
    private final BigFigure chance = new BigFigure("trade-card-chance", "Chance");
    private final Label ratio = new Label();
    private final Label time = new Label();
    private final VBox rows = new VBox(1);
    private final Label note = new Label();
    private final Button plan = new Button("Handelsplan");
    private final Node practise;
    private final PauseTransition searchSoon = new PauseTransition(SOON), quiet = new PauseTransition(QUIET);
    private final Timeline prices = new Timeline(new KeyFrame(PRICE, event -> refreshPrice()));

    /**
     * @param charted security the chart shows now; null while it shows none
     * @param venue   where its prices come from
     * @param own     security of the window: another one than the charted when it is a warrant whose share is shown
     */
    public TradeCard(DesktopContext context, FxWorkspace workspace, CandleChart chart, Supplier<Instrument> charted, Supplier<Listing> venue,
                     Supplier<Instrument> own) {
        this.context = context;
        this.workspace = workspace;
        this.chart = chart;
        this.charted = charted;
        this.venue = venue;
        this.own = own;
        desk = context.trading();
        editor = new PlanEditor(desk.plans(), desk.environment().clock());
        products = new PlanProducts(desk, () -> context.research().findOr(FittingProducts.class, FittingProducts.none()), this::links, context.listingPreference());
        // Nothing drawn is kept as a plan by itself.
        deeds = new PlanDeeds(context, workspace, editor, () -> false, this::say);
        practise = deeds.practise();
        reading = new Async(context.worker());
        refreshing = new Async(context.worker());
        converting = new Async(context.worker());
        prices.setCycleCount(Timeline.INDEFINITE);
        searchSoon.setOnFinished(event -> search());
        quiet.setOnFinished(event -> say("", false));
        following = context.research().find(TraderProfiles.class).map(profiles -> profiles.onChange(profile -> Async.onFx(this::profileChanged))).orElse(() -> { });
        build();
    }

    private void build() {
        card.setId("trade-card");
        card.getStyleClass().add("trade-card");
        card.setMinWidth(WIDTH);
        card.setPrefWidth(WIDTH);
        card.setMaxWidth(WIDTH);
        what.setId("trade-card-product");
        what.getStyleClass().add("choice-menu");
        what.setAccessibleText("Was gekauft wird");
        what.setFocusTraversable(false);
        what.setMaxWidth(Double.MAX_VALUE);
        what.setOnShowing(event -> fillMenu());
        busy.setId("trade-card-busy");
        busy.setMinSize(13, 13);
        busy.setPrefSize(13, 13);
        busy.setMaxSize(13, 13);
        pieces.setId("trade-card-pieces");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox amount = new HBox(6, pieces, gap, busy);
        amount.setAlignment(Pos.CENTER_LEFT);
        risk.setMinWidth(Region.USE_PREF_SIZE);
        chance.setMinWidth(Region.USE_PREF_SIZE);
        HBox figures = new HBox(18, risk, chance);
        ratio.setId("trade-card-ratio");
        time.setId("trade-card-time");
        rows.getChildren().addAll(row("Chance je Euro Risiko", ratio), row("Haltedauer", time));
        note.setId("trade-card-note");
        note.getStyleClass().add("muted");
        note.setWrapText(true);
        note.setMinHeight(Region.USE_PREF_SIZE);
        plan.setId("trade-card-plan");
        plan.getStyleClass().add("plan-deed");
        plan.setGraphic(Icons.of(Icons.TICKET, 14));
        plan.setGraphicTextGap(5);
        tip(plan, "Übernimmt Einstieg, Stopp, Ziel und das Papier in den Handelsplan.");
        plan.setOnAction(event -> plan());
        AdvisorMay.press(plan);
        HBox actions = new HBox(6, plan, practise);
        actions.setAlignment(Pos.CENTER_LEFT);
        card.getChildren().addAll(what, amount, figures, rows, note, actions);
        Confidential.mark(card);
        show();
    }

    private static HBox row(String name, Label value) {
        Label meaning = Terms.explain(new Label(name), name);
        meaning.getStyleClass().add("muted");
        meaning.setMinWidth(Region.USE_PREF_SIZE);
        value.setMinWidth(Region.USE_PREF_SIZE);
        Region between = new Region();
        HBox.setHgrow(between, Priority.ALWAYS);
        return new HBox(6, meaning, between, value);
    }

    @Override public Region card() {
        return card;
    }

    /** In a low chart only what counts most: what is bought, how much of it, and what can be lost and won. */
    @Override public void room(double height) {
        boolean all = height >= FULL;
        if (rows.isManaged() == all) return;
        rows.setManaged(all);
        rows.setVisible(all);
        note();
    }

    // ── Going along with the drawing ───────────────────────────

    @Override public boolean follow(Drawing now) {
        ChanceRiskTool.Levels drawn = now == null ? null : ChanceRiskTool.levels(now).orElse(null);
        Instrument shown = charted.get();
        if (drawn == null || shown == null) {
            leave();
            return false;
        }
        latest = now;
        ChanceRiskTool.Span wide = ChanceRiskTool.span(now);
        boolean other = !now.id().equals(drawing) || !shown.equals(security) || !Objects.equals(venue.get(), listing);
        if (other) {
            if (!now.id().equals(drawing)) wanted = null;
            drawing = now.id();
            levels = drawn;
            span = wide;
            begin(shown, venue.get());
        } else if (!drawn.equals(levels) || !wide.equals(span)) {
            levels = drawn;
            span = wide;
            drawn();
        }
        return true;
    }

    private void leave() {
        if (drawing == null) return;
        drawing = null;
        latest = null;
        levels = null;
        wanted = null;
        prices.stop();
        stopSearching();
        say("", false);
    }

    private void begin(Instrument shown, Listing at) {
        boolean known = basis != null && shown.equals(security) && Objects.equals(at, listing) && now() - readAt < LASTS;
        security = shown;
        listing = at;
        stopSearching();
        offer = null;
        problem = "";
        prices.playFromStart();
        if (known) {
            start();
            return;
        }
        basis = null;
        itself = links().find(shown).product();
        show();
        reading.run(() -> PlanBasis.read(desk, shown, at, context.research().find(DailyHistory.class).orElse(null)), found -> {
            if (!shown.equals(security) || !Objects.equals(at, listing)) return;
            basis = found;
            readAt = now();
            if (drawing != null) start();
        }, failure -> {
            problem = failure.getMessage() == null ? "Die Kurse konnten nicht gelesen werden." : failure.getMessage();
            show();
        });
    }

    private static long now() {
        return System.nanoTime() / 1_000_000_000L;
    }

    /** The proposals for this drawing, with what the user has chosen for it. */
    private void start() {
        editor.begin(basis, profile());
        String kind = latest.attribute(KIND), product = latest.attribute(PRODUCT);
        if (itself) editor.kind(TraderProfile.Product.SHARE);
        else if (!product.isEmpty()) reference(product).ifPresent(wanted -> editor.buy(wanted, links().find(wanted).terms().orElse(null)));
        else if (!kind.isEmpty()) kind(kind).ifPresent(editor::kind);
        else productOfWindow().ifPresent(link -> editor.buy(InstrumentRef.of(link.instrument()), link.terms().orElse(null)));
        searchedFor = null;
        drawn();
        search();
    }

    /** The warrant this window is about, while its chart shows the share behind it. */
    private Optional<ProductLink> productOfWindow() {
        Instrument mine = own.get();
        if (mine == null || mine.equals(security)) return Optional.empty();
        return Optional.of(links().find(mine)).filter(link -> link.product() && link.known() && link.type().gainsWhenUnderlyingRises()
                && InstrumentRef.of(link.subject()).sameInstrument(InstrumentRef.of(security)));
    }

    /** Another box: new figures at once, and a look whether something else fits better as soon as the mouse rests. */
    private void drawn() {
        if (basis != null) {
            PlanIdea.Prices now = prices();
            editor.prices(now);
            days = tradingDays(span);
            editor.holdingDays(Math.max(1, days));
            if (searchedFor == null || moved(searchedFor, now) || searchedDays != editor.holdingDays()) searchSoon.playFromStart();
        }
        show();
    }

    /** Trading days after the day the box begins on, up to the one it ends on. */
    private int tradingDays(ChanceRiskTool.Span wide) {
        LocalDate from = day(wide.from()), to = day(wide.to());
        TradingCalendar calendar = basis.calendar();
        if (calendar != null) return calendar.tradingDaysBetween(from, to);
        return (int) from.plusDays(1).datesUntil(to.isAfter(from) ? to.plusDays(1) : from.plusDays(1))
                .filter(day -> day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY).count();
    }

    /** Candles of whole days begin at midnight here, wherever they come from. */
    private static LocalDate day(Instant time) {
        return LocalDate.ofInstant(time, ZoneId.systemDefault());
    }

    private PlanIdea.Prices prices() {
        return new PlanIdea.Prices(BigDecimal.valueOf(levels.entry()), BigDecimal.valueOf(levels.stop()), BigDecimal.valueOf(levels.target()), basis.currency());
    }

    private static boolean moved(PlanIdea.Prices before, PlanIdea.Prices now) {
        return moved(before.entry(), now.entry()) || moved(before.stop(), now.stop()) || moved(before.target(), now.target());
    }

    private static boolean moved(BigDecimal before, BigDecimal now) {
        return Math.abs(now.doubleValue() / before.doubleValue() - 1) > NOTICEABLE;
    }

    private void refreshPrice() {
        if (basis == null || drawing == null || card.getScene() == null || !card.isVisible()) return;
        PlanBasis before = basis;
        refreshing.run(() -> before.now(desk), latest -> {
            if (latest == before || basis != before || drawing == null) return;
            boolean noticeable = before.price() == null || latest.price() != null && moved(before.price(), latest.price());
            basis = latest;
            editor.refresh(latest, profile());
            if (noticeable) search();
            show();
        }, failure -> { });
    }

    private void profileChanged() {
        if (basis == null || drawing == null) return;
        editor.refresh(basis, profile());
        editor.holdingDays(Math.max(1, days));
        search();
        show();
    }

    private TraderProfile profile() {
        return context.research().find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard);
    }

    private ProductLinks links() {
        return context.research().findOr(ProductLinks.class, ProductLinks.none());
    }

    // ── What is bought ─────────────────────────────────────────

    private void stopSearching() {
        round++;
        searchSoon.stop();
        if (searching != null) searching.close();
        searching = null;
    }

    private void search() {
        stopSearching();
        if (basis == null || drawing == null) return;
        int mine = round;
        searchedFor = prices();
        searchedDays = editor.holdingDays();
        editor.wish().ifPresent(wish -> searching = products.find(wish, found -> Async.onFx(() -> {
            if (mine != round) return;
            offer = found;
            editor.offer(found);
            if (!what.isShowing()) fillMenu();
            show();
            if (!found.searching()) deliver();
        })));
    }

    /** Done at once, or as soon as it is known what is bought. */
    private void whenKnown(Runnable deed) {
        wanted = deed;
        if (basis != null && offer != null && !offer.searching()) deliver();
    }

    private void deliver() {
        Runnable deed = wanted;
        wanted = null;
        if (deed != null) deed.run();
    }

    private static final TraderProfile.Product[] KINDS = {TraderProfile.Product.SHARE, TraderProfile.Product.WARRANT, TraderProfile.Product.KNOCK_OUT,
            TraderProfile.Product.CERTIFICATE};

    private static String label(TraderProfile.Product kind) {
        return kind == TraderProfile.Product.SHARE ? "Aktie" : kind.label();
    }

    /** The products that fit, each with what it would win at the same risk, then the kinds to choose from. */
    private void fillMenu() {
        List<MenuItem> items = new ArrayList<>();
        ToggleGroup found = new ToggleGroup(), kinds = new ToggleGroup();
        if (basis != null && offer != null && editor.kind() != TraderProfile.Product.SHARE) {
            for (PlanProduct product : offer.products().stream().filter(PlanProduct::real).limit(MOST).toList()) {
                String gain = editor.outlook(product).filter(outlook -> !outlook.none()).map(outlook -> "  ·  " + TradingText.roundEuro(outlook.chance().amount())).orElse("");
                RadioMenuItem item = new RadioMenuItem(name(product) + gain);
                item.setToggleGroup(found);
                item.setSelected(product.same(editor.product().orElse(null)));
                item.setOnAction(event -> choose(product));
                MenuTips.tip(item, about(product));
                items.add(item);
            }
            if (!items.isEmpty()) items.add(new SeparatorMenuItem());
        }
        if (!itself) {
            boolean index = basis != null && basis.share().isIndex();
            for (TraderProfile.Product kind : KINDS) {
                RadioMenuItem item = new RadioMenuItem(label(kind));
                item.setToggleGroup(kinds);
                item.setSelected(basis != null && editor.kind() == kind);
                item.setOnAction(event -> choose(kind));
                if (basis == null) item.setDisable(true);
                else if (index && kind == TraderProfile.Product.SHARE) {
                    item.setDisable(true);
                    MenuTips.tip(item, "Einen Index kann man nicht kaufen, nur Papiere darauf.");
                }
                items.add(item);
            }
            items.add(new SeparatorMenuItem());
        }
        items.add(TraderProfilePane.menuItem(context.research(), what));
        what.getItems().setAll(items);
    }

    /** With its last day, so that two of them can be told apart: "Call 180 bis 19. März". */
    private String name(PlanProduct product) {
        return product.name() + product.lastDay().map(day -> " bis " + (day.getYear() == basis.today().getYear() ? DAY : DAY_AND_YEAR).format(day)).orElse("");
    }

    /** As short as the card needs it: "Call 180 bis Sept. 2027". */
    private String title(PlanProduct product) {
        if (product.source() != PlanProduct.Source.SHARE) return product.name() + product.lastDay().map(day -> " bis " + MONTH.format(day)).orElse("");
        if (!itself) return label(TraderProfile.Product.SHARE);
        ProductLink link = links().find(basis.share());
        return link.terms().map(terms -> PlanProduct.name(terms) + link.lastDay().map(day -> " bis " + MONTH.format(day)).orElse("")).filter(name -> !name.isBlank()).orElse(product.name());
    }

    private static String about(PlanProduct product) {
        StringBuilder text = new StringBuilder();
        if (product.product() != null && !product.product().wkn().isBlank()) text.append("WKN ").append(product.product().wkn()).append(", ");
        text.append("Hebel ").append(TradingText.number(BigDecimal.valueOf(product.leverage()), 1));
        if (product.ask() != null) text.append(", kostet ").append((TradingText.price(product.ask()) + " " + TradingText.symbol(product.currency())).strip());
        for (String concern : product.concerns()) text.append('\n').append(concern);
        return text.toString();
    }

    private void choose(PlanProduct product) {
        editor.choose(product);
        InstrumentRef bought = product.product();
        links().learn(ProductLinks.instrument(bought), basis.share(), product.terms());
        keep(editor.kind(), bought);
        show();
    }

    private void choose(TraderProfile.Product kind) {
        editor.kind(kind);
        offer = null;
        keep(kind, null);
        search();
        show();
    }

    /** The drawing remembers it, so the box says the same tomorrow. */
    private void keep(TraderProfile.Product kind, InstrumentRef product) {
        if (latest == null || chart.drawings().selected().filter(selected -> selected.id().equals(drawing)).isEmpty()) return;
        String reference = product == null ? "" : String.join(BETWEEN, product.instrumentId(), product.wkn(), product.isin(), product.name().replace(BETWEEN, " "));
        chart.drawings().updateSelected(now -> now.withAttribute(KIND, kind.name()).withAttribute(PRODUCT, reference));
    }

    private static Optional<TraderProfile.Product> kind(String kept) {
        try {
            return Optional.of(TraderProfile.Product.valueOf(kept));
        } catch (IllegalArgumentException unknown) {
            return Optional.empty();
        }
    }

    private static Optional<InstrumentRef> reference(String kept) {
        String[] parts = kept.split("\\" + BETWEEN, 4);
        return parts.length < 4 || parts[0].isBlank() && parts[1].isBlank() && parts[2].isBlank() ? Optional.empty()
                : Optional.of(new InstrumentRef(parts[0], parts[1], parts[2], parts[3]));
    }

    // ── What the card says ─────────────────────────────────────

    private void show() {
        PlanOutlook outlook = basis == null || levels == null ? null : editor.outlook().orElse(null);
        PlanProduct product = basis == null ? null : editor.product().orElse(null);
        boolean there = outlook != null && product != null, waiting = problem.isEmpty() && (basis == null || offer == null || offer.searching());
        what.setText(there ? title(product) : basis == null || itself ? "–" : label(editor.kind()));
        tip(what, !there ? "Was gekauft wird" : product.product() == null ? "Ein typisches Papier als Beispiel. Kaufen kann man es nicht."
                : product.source() == PlanProduct.Source.SHARE ? product.name() : name(product) + "\n" + about(product));
        busy.setVisible(waiting);
        boolean any = there && !outlook.none();
        pieces.setText(any ? TradingText.quantity(outlook.quantity()) + " Stück für " + TradingText.money(outlook.stake())
                : there ? "Kein Stück passt zum erlaubten Verlust." : waiting ? "Wird berechnet …" : "–");
        counted = !there ? "" : any ? "So viele, dass am Stopp höchstens " + TradingText.wholeEuro(editor.risk()) + " verloren gehen."
                : "Schon ein Stück würde am Stopp " + TradingText.aboutEuro(outlook.onePiece().amount()) + " verlieren.";
        String fees = !there ? "" : " Gebühren für Kauf und Verkauf sind " + (outlook.costsAssumed() ? "geschätzt und " : "") + "eingerechnet.";
        risk.show(any ? TradingText.roundEuro(outlook.risk().amount().negate()) : "",
                any ? "So viel ist weg, wenn der Kurs auf den Stopp fällt: " + percent(outlook.riskPart()) + " vom Einsatz." + fees : "", any ? -1 : 0);
        chance.show(any ? TradingText.roundEuro(outlook.chance().amount()) : "", any ? "So viel bleibt, wenn der Kurs das Ziel erreicht: " + percent(outlook.chancePart())
                + " auf den Einsatz." + (product.source() == PlanProduct.Source.SHARE ? "" : " Gerechnet für das Ende der Haltedauer.") + fees : "", any ? outlook.chance().signum() : 0);
        // Without a product the prices alone say it, though without what the bank takes.
        Optional<Double> weighed = (any ? outlook.chancePerRisk() : Optional.ofNullable(levels).map(ChanceRiskTool.Levels::chancePerRisk)).filter(value -> value > 0);
        ratio.setText(weighed.map(value -> String.format(Locale.GERMANY, "%.2f €", value)).orElse("–"));
        tip(ratio, (any ? "" : "Nur aus den drei Kursen gerechnet, ohne Gebühren. ")
                + "Mindestens das Doppelte ist üblich: Dann genügt es, wenn gut jeder dritte Kauf aufgeht.");
        time.setText(basis == null || levels == null ? "–" : lasting());
        tip(time, basis == null ? "" : "So lange, wie der Kasten breit ist. Von heute an bis zum " + day(editor.until()) + ".");
        PlanHints.Hint hint = !there || waiting ? null : PlanHints.of(editor, List.of()).stream().filter(PlanHints.Hint::grave).findFirst().orElse(null);
        words = !said.isEmpty() ? said : !problem.isEmpty() ? problem : offer == null || offer.searching() ? "" : !offer.message().isEmpty() ? offer.message()
                + (product != null && !product.real() ? " Gerechnet wird mit einem Beispiel." : "") : hint != null ? hint.text() : "";
        note.setText(words);
        tip(note, hint != null && words.equals(hint.text()) ? hint.why() : "");
        note();
        plan.setDisable(basis == null || workspace == null);
        practise.setDisable(basis == null);
        if (basis != null) deeds.show();
    }

    /** Where there is no room for a sentence it stands in the tooltip of the number of pieces. */
    private void note() {
        boolean shown = !words.isEmpty() && rows.isManaged();
        note.setVisible(shown);
        note.setManaged(shown);
        tip(pieces, shown || words.isEmpty() ? counted : words);
    }

    private String lasting() {
        return days == 0 ? "am selben Tag" : days == 1 ? "1 Börsentag" : days + " Börsentage";
    }

    private String day(LocalDate day) {
        return (day.getYear() == basis.today().getYear() ? DAY : DAY_AND_YEAR).format(day);
    }

    /** What the card says, in one line for an advisor. */
    @Override public String words() {
        if (levels == null) return "";
        String unit = basis == null ? "" : TradingText.symbol(basis.currency());
        List<String> parts = new ArrayList<>();
        parts.add("Einstieg " + price(BigDecimal.valueOf(levels.entry()), unit) + ", Stopp " + price(BigDecimal.valueOf(levels.stop()), unit) + ", Ziel "
                + price(BigDecimal.valueOf(levels.target()), unit));
        if (basis == null) return parts.get(0);
        parts.add("Haltedauer " + lasting());
        editor.product().ifPresent(product -> {
            String wkn = product.product() == null || product.product().wkn().isBlank() ? "" : " (WKN " + product.product().wkn() + ")";
            parts.add((product.real() ? "gekauft wird " : "gerechnet mit dem Beispiel ") + (product.source() == PlanProduct.Source.SHARE ? product.name() : name(product)) + wkn);
        });
        parts.add(pieces.getText());
        editor.outlook().filter(outlook -> !outlook.none()).ifPresent(outlook -> parts.add("Risiko " + risk.text() + ", Chance " + chance.text() + ", je Euro Risiko "
                + ratio.getText()));
        if (!words.isEmpty()) parts.add(words);
        return String.join(" · ", parts);
    }

    /** What else can be done with the trade in hand, for the menu of its box; the words are those of the buttons. */
    public List<MenuItem> menuItems() {
        MenuItem toPlan = new MenuItem(plan.getText(), Icons.of(Icons.TICKET, 14)), toPractice = new MenuItem("Üben", Icons.of(Icons.FLASK, 14));
        toPlan.setId("trade-menu-plan");
        MenuTips.tip(toPlan, plan.getTooltip().getText());
        toPlan.setDisable(workspace == null);
        toPlan.setOnAction(event -> whenKnown(this::plan));
        toPractice.setId("trade-menu-practise");
        toPractice.setOnAction(event -> whenKnown(deeds::startPractice));
        return List.of(toPlan, toPractice);
    }

    /** The words change with every movement of the mouse, the tooltip stays the same one. */
    private static void tip(Control control, String text) {
        if (text.isEmpty()) control.setTooltip(null);
        else if (control.getTooltip() == null) control.setTooltip(PlanPriceField.tip(text));
        else control.getTooltip().setText(text);
    }

    private static String percent(double part) {
        return TradingText.wholePercent(part * 100);
    }

    private void say(String text, boolean wrong) {
        if (text.equals(said)) return;
        said = text;
        quiet.stop();
        if (!text.isEmpty()) quiet.playFromStart();
        if (drawing != null) show();
    }

    // ── Going on elsewhere ─────────────────────────────────────

    /** Opens the trade plan with these prices and this product. */
    void plan() {
        if (basis == null || levels == null || workspace == null) return;
        PlanProduct product = editor.product().filter(PlanProduct::real).orElse(null);
        if (itself) {
            planForProduct();
            return;
        }
        InstrumentRef bought = editor.named().orElse(product == null ? null : product.product());
        DerivativeTerms terms = product == null || !product.product().sameInstrument(bought) ? null : product.terms();
        TradingActions.plan(context, workspace, TradingWorkbench.PlanRequest.about(basis.share(), basis.listing()).with(idea(prices())).buying(bought, terms));
    }

    private PlanIdea idea(PlanIdea.Prices prices) {
        String unit = TradingText.symbol(prices.currency());
        return new PlanIdea(PlanIdea.Kind.COURSE, "Im Chart gezeichnet: Kauf bei " + price(prices.entry(), unit) + ", Ziel " + price(prices.target(), unit) + ", Stopp "
                + price(prices.stop(), unit) + ".", "", null, prices, null, List.of(), null, editor.holdingDays());
    }

    private static String price(BigDecimal value, String unit) {
        return (TradingText.price(value) + " " + unit).strip();
    }

    /** A plan counts in prices of the share, so those of the product are turned into them, for the end of the holding time as everywhere in it. */
    private void planForProduct() {
        Instrument paper = basis.share();
        PlanIdea.Prices drawn = prices();
        LocalDate today = basis.today(), until = editor.until();
        ProductSituations situations = context.research().find(ProductSituations.class).orElse(null);
        converting.run(() -> situations == null ? null : situations.now(paper, null), situation -> {
            PlanIdea idea = situation == null ? null : behind(situation, drawn, today, until).map(this::idea).orElse(null);
            ProductLink link = links().find(paper);
            if (idea == null) say("Die Kurse lassen sich gerade nicht auf den Basiswert umrechnen. Der Plan schlägt eigene vor.", true);
            TradingActions.plan(context, workspace, TradingWorkbench.PlanRequest.about(link.subject(), link.listing().orElse(null)).with(idea)
                    .buying(InstrumentRef.of(paper), link.terms().orElse(null)));
        }, failure -> say("Die Kurse lassen sich gerade nicht auf den Basiswert umrechnen.", true));
    }

    private static Optional<PlanIdea.Prices> behind(ProductSituation situation, PlanIdea.Prices drawn, LocalDate today, LocalDate until) {
        BigDecimal entry = situation.underlyingForCost(drawn.entry(), today).orElse(null), stop = situation.underlyingAt(drawn.stop(), until).orElse(null),
                target = situation.underlyingAt(drawn.target(), until).orElse(null);
        String currency = situation.link().terms().map(DerivativeTerms::underlyingCurrency).orElse("");
        return entry == null || stop == null || target == null || stop.compareTo(entry) >= 0 || target.compareTo(entry) <= 0 ? Optional.empty()
                : Optional.of(new PlanIdea.Prices(entry, stop, target, situation.link().subject().isIndex() ? "" : currency));
    }

    @Override public void close() {
        leave();
        following.close();
        reading.close();
        refreshing.close();
        converting.close();
        deeds.close();
    }
}
