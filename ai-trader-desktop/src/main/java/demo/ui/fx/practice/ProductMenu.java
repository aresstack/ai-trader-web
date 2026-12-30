package demo.ui.fx.practice;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.finder.FittingProducts.Gap;
import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeExit;
import com.aresstack.aitrader.application.practice.ProductOffers;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.workspace.DesktopContext;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * "Passenden Schein im Übungskonto kaufen" in the right-click menu of a share or index: the best product of up to
 * three kinds the user trades, each with what it brings at the target and costs at the stop. They are looked for only
 * while the menu is open. A click fills in the order ticket with pieces, target and stop; it never sends.
 */
final class ProductMenu extends Menu {
    /** Whoever only passes on the way to another entry asks nobody. */
    private static final Duration DWELL = Duration.millis(250);
    private static final double WIDTH = 400;

    private final PracticeDesk desk;
    private final Instrument underlying;
    private final FittingProducts search;
    private final ProductLinks links;
    /** Where the user wants to sell the share again, as far as that is said; asked whenever the menu opens. */
    private final Supplier<PracticeExit> wished;
    /** What to look for; asks for the present price, so it runs on the worker. */
    private final Function<PracticeExit, List<Request>> questions;
    private final Function<InstrumentRef, Optional<Instrument>> instruments;
    private final Executor worker;
    private final Consumer<String> problem;
    private final PauseTransition dwell = new PauseTransition(DWELL);
    private final List<Subscription> searches = new ArrayList<>();
    private final Map<Request, Result> results = new HashMap<>();
    private List<Request> asked = List.of();
    /** An answer to an earlier opening comes too late. */
    private int opening;

    /** The entry for what was clicked, in a chart with the price under the pointer as the target; empty where nothing {@link #fits}. */
    static Optional<ProductMenu> on(InstrumentActions.Target target, PracticeDesk desk, DesktopContext context, Consumer<String> problem) {
        PracticeExit pointed = new PracticeExit(null, target.price() == null ? null : ProductOffers.meant(target.price()));
        return on(target.instrument(), target.listing(), () -> pointed, desk, context, problem);
    }

    /** @param wished where the user wants to sell the share again, asked whenever the menu opens; nothing said is an empty one */
    static Optional<ProductMenu> on(Instrument underlying, Listing listing, Supplier<PracticeExit> wished, PracticeDesk desk, DesktopContext context,
                                    Consumer<String> problem) {
        ResearchServices services = context.research();
        FittingProducts search = services.find(FittingProducts.class).orElse(null);
        if (search == null || context.trading() == null || !fits(underlying, services)) return Optional.empty();
        return Optional.of(new ProductMenu(desk, underlying, search, services.findOr(ProductLinks.class, ProductLinks.none()), wished,
                exit -> ProductOffers.requests(underlying, profile(services), pointed(listing, exit, context.overview())),
                context.trading().data()::instrument, context.worker(), problem));
    }

    /** Whether products on this security are of any use: not for a product itself, nor for a user who buys none. */
    static boolean fits(Instrument underlying, ResearchServices services) {
        return ProductOffers.wanted(profile(services)) && !services.findOr(ProductLinks.class, ProductLinks.none()).find(underlying).product();
    }

    private static TraderProfile profile(ResearchServices services) {
        return services.find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard);
    }

    /** The target with the price the share has now; null where nobody has named one. */
    private static ProductOffers.Pointed pointed(Listing listing, PracticeExit exit, MarketOverview overview) {
        if (exit.target() == null || listing == null) return null;
        try {
            return overview.marketData(listing).last().map(MarketDataSnapshot.Quote::price)
                    .map(now -> new ProductOffers.Pointed(exit.target(), now, listing.currency(), exit.stop())).orElse(null);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private ProductMenu(PracticeDesk desk, Instrument underlying, FittingProducts search, ProductLinks links, Supplier<PracticeExit> wished,
                        Function<PracticeExit, List<Request>> questions, Function<InstrumentRef, Optional<Instrument>> instruments, Executor worker,
                        Consumer<String> problem) {
        super("Passenden Schein im Übungskonto kaufen");
        this.desk = desk;
        this.underlying = underlying;
        this.search = search;
        this.links = links;
        this.wished = wished;
        this.questions = questions;
        this.instruments = instruments;
        this.worker = worker;
        this.problem = problem;
        setId("practice-product");
        show(List.of());
        dwell.setOnFinished(event -> open());
        setOnShowing(event -> dwell.playFromStart());
        setOnHidden(event -> stop());
    }

    /** The same offers behind a button of their own. */
    MenuButton button(String name, String explanation) {
        MenuButton button = new MenuButton(name);
        button.setId("practice-offers");
        button.setTooltip(new Tooltip(explanation));
        fill(button, List.of());
        return button;
    }

    /** Shows the offers in the menu of this button, above the entries it has besides. */
    void fill(MenuButton button, List<MenuItem> besides) {
        Runnable show = () -> {
            List<MenuItem> all = new ArrayList<>(getItems());
            all.addAll(besides);
            button.getItems().setAll(all);
        };
        show.run();
        getItems().addListener((ListChangeListener<MenuItem>) change -> show.run());
        button.showingProperty().addListener((observable, before, showing) -> {
            if (showing) open();
            else stop();
        });
    }

    private void open() {
        int turn = ++opening;
        PracticeExit exit = wished.get();
        worker.execute(() -> {
            List<Request> requests = questions.apply(exit);
            Platform.runLater(() -> ask(requests, turn));
        });
    }

    private void ask(List<Request> requests, int turn) {
        if (turn != opening) return;
        // What was found for another target must not be clicked any more.
        if (!requests.equals(asked)) show(requests);
        asked = requests;
        // Of several searches the latest is answered first.
        for (Request request : requests.reversed()) {
            searches.add(search.search(request, result -> Platform.runLater(() -> {
                if (turn != opening) return;
                results.put(request, result);
                show(asked);
            })));
        }
    }

    private void stop() {
        dwell.stop();
        opening++;
        searches.forEach(Subscription::close);
        searches.clear();
    }

    // ── What the menu shows ─────────────────────────────────────

    private void show(List<Request> requests) {
        List<MenuItem> items = new ArrayList<>();
        for (Request request : requests) {
            Result result = results.get(request);
            if (result == null || result.expectation() == null) continue;
            List<FittingProduct> products = result.bestOfEach().stream().filter(product -> product.answer().suitable()).toList();
            if (products.isEmpty()) continue;
            String expected = PracticeWords.expectation(underlying.name(), result.expectation(), unit(result), LocalDate.ofInstant(result.at(), ZoneId.systemDefault()));
            items.add(line(expected, "practice-product-heading"));
            for (FittingProduct product : products) items.add(offer(product, result, expected));
        }
        boolean searching = requests.isEmpty() || requests.stream().anyMatch(request -> results.get(request) == null || !results.get(request).finished());
        if (searching) items.add(line(items.isEmpty() ? "Sucht passende Scheine auf " + underlying.name() + " …" : "Sucht weiter …", "practice-product-note"));
        else if (items.isEmpty()) items.add(line(nothing(requests), "practice-product-note"));
        // An open menu shows a copy of its entries, so what is found while it is open goes into that one as well.
        ContextMenu open = isShowing() && !getItems().isEmpty() ? getItems().getFirst().getParentPopup() : null;
        getItems().setAll(items);
        if (open != null && open.isShowing()) open.getItems().setAll(items);
    }

    /** An index is counted in points, whatever currency its products pay in. */
    private String unit(Result result) {
        return underlying.isIndex() ? "PKT" : result.currency();
    }

    /** Why there is nothing to offer, in the words of the search. */
    private String nothing(List<Request> requests) {
        List<Result> all = requests.stream().map(results::get).toList();
        return all.stream().map(Result::message).filter(message -> !message.isBlank()).findFirst()
                .or(() -> all.stream().flatMap(result -> result.gaps().stream()).map(Gap::reason).findFirst())
                .orElse("Dafür gibt es gerade keinen passenden Schein.");
    }

    /** A line to read; it does nothing and does not close the menu. */
    static MenuItem line(String text, String style) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add(style);
        CustomMenuItem item = new CustomMenuItem(new Row(label), false);
        item.setText(text);
        item.getStyleClass().add("practice-product-line");
        return item;
    }

    private MenuItem offer(FittingProduct product, Result result, String expected) {
        String name = ProductText.brief(link(product));
        Label title = new Label(name);
        title.getStyleClass().add("practice-product-name");
        Label price = new Label(PracticeWords.price(product.answer().ask(), product.answer().invested().currency()));
        price.setMinWidth(Region.USE_PREF_SIZE);
        Region between = new Region();
        HBox.setHgrow(between, Priority.ALWAYS);
        HBox head = new HBox(12, title, between, price);
        head.setAlignment(Pos.BASELINE_LEFT);
        // A sum and its unit stay in one line.
        Label outcome = new Label(PracticeWords.outcome(product.answer(), unit(result)).replace(" €", "\u00a0€").replace(" Pkt.", "\u00a0Pkt."));
        outcome.getStyleClass().add("practice-product-note");
        outcome.setWrapText(true);
        Row content = new Row(head, outcome);
        explain(content, product);
        CustomMenuItem item = new CustomMenuItem(content);
        item.setText(name);
        item.setId("practice-product-" + product.family().name().toLowerCase(java.util.Locale.ROOT));
        item.setOnAction(event -> choose(product, name, expected));
        return item;
    }

    /** A menu asks how high its entries are without saying how wide; a text that needs two lines has to know. */
    private static final class Row extends VBox {
        Row(Node... lines) {
            super(1, lines);
            setPrefWidth(WIDTH);
        }

        @Override public Orientation getContentBias() {
            return null;
        }

        @Override protected double computePrefHeight(double width) {
            return super.computePrefHeight(WIDTH);
        }

        @Override protected double computeMinHeight(double width) {
            return super.computeMinHeight(WIDTH);
        }
    }

    /** What the kind is good for, what to watch out for, and which rule of thumb this one does not keep. */
    private static void explain(Node node, FittingProduct product) {
        StringBuilder text = new StringBuilder(product.family().explanation());
        product.broken().forEach(check -> text.append("\n\n").append(check.rule().label()).append(": ").append(check.text()).append(". ").append(check.rule().reason()));
        Tooltip tooltip = new Tooltip(text.toString());
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(WIDTH);
        Tooltip.install(node, tooltip);
    }

    private ProductLink link(FittingProduct product) {
        DerivativeTerms terms = product.answer().terms();
        return ProductLink.searching(ProductLinks.instrument(product.product())).withTerms(terms, Optional.empty(), null).to(underlying, Optional.empty());
    }

    // ── What a click does ───────────────────────────────────────

    private void choose(FittingProduct product, String name, String expected) {
        ProductOffers.Entries entries = ProductOffers.entries(product);
        BigDecimal pieces = entries.quantity();
        worker.execute(() -> {
            Optional<Instrument> found = instruments.apply(product.product());
            if (found.isEmpty()) {
                problem.accept(name + " ist gerade nicht zu finden. Versuch es gleich noch einmal oder gib " + product.product().key() + " oben in die Suche ein.");
                return;
            }
            // The search knows what moves it, so no window has to ask again.
            links.learn(found.get(), underlying, product.answer().terms());
            desk.prepare(new PracticeTicket(found.get(), null, OrderDraft.Side.BUY, pieces, null, entries.stop(), entries.target(), expected));
        });
    }
}
