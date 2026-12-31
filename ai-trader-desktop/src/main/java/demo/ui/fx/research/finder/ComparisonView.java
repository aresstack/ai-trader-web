package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.AnswerText;
import com.aresstack.aitrader.application.finder.ComparisonText;
import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts.Gap;
import com.aresstack.aitrader.application.finder.FittingProducts.Picked;
import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.finder.FittingProducts.State;
import com.aresstack.aitrader.application.finder.Opinion;
import com.aresstack.aitrader.application.finder.VariedChoice;
import com.aresstack.aitrader.application.export.CsvTable;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.finder.ProductNames;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.export.CsvExportDialog;
import demo.ui.fx.export.ExportActions;
import demo.ui.fx.export.PrintPages;
import demo.ui.fx.export.PrintPreview;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.finder.Compared.Wanted;
import demo.ui.fx.research.finder.ComparisonTable.Column;
import demo.ui.fx.research.finder.FinderDesk.Errand;
import demo.ui.fx.research.finder.FinderDesk.Held;
import demo.ui.fx.research.finder.Lineup.Place;
import demo.ui.fx.research.finder.Lineup.Why;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Products on one share beside each other, up to five: what they bring in every case, what they cost and which is the
 * best for what, with the picture of gain and loss. It is filled as soon as a share is there: with what the user keeps
 * in the picture of the search windows or looks at there, and as long as that leaves him no choice with suggestions.
 * From the first time he adds something or takes something away nothing comes by itself any more.
 */
public final class ComparisonView extends BorderPane implements AutoCloseable {
    /** The user goes through his watchlist with the arrow keys; only where he stays something is asked. */
    private static final Duration SHARE_PAUSE = Duration.millis(450), WORD_PAUSE = Duration.millis(250);
    /** Older prices are asked for again as soon as the user turns to the window. */
    private static final java.time.Duration FRESH = java.time.Duration.ofMinutes(5);
    /** So much room the picture needs beside the table, and so much height below it. */
    private static final double PICTURE = 290, WIDEST_PICTURE = 760, BELOW = 620, LEAST_BESIDE = 300;
    /** Below this height the table counts more than the chosen product in words. */
    private static final double LOW = 480, VERY_LOW = 330;
    /** What stands in no place opens as wide as this. */
    private static final double APART_WIDTH = 460;
    private static final int MOST_OFFERED = 6;
    private static final String KEEP = "Im Vergleich behalten", TAKE_AWAY = "Aus dem Vergleich nehmen", AGAIN = "Erneut versuchen";

    /** Everything the figures of a product depend on besides its prices. */
    private record Said(Opinion opinion, String currency, TraderProfile profile) {
    }

    /**
     * @param at    how old its price is
     * @param asked when somebody asked for it last; the broker may have had no newer price then
     */
    private record Known(FittingProduct product, Said said, Instant at, Instant asked) {
    }

    private final FinderDesk desk;
    private final FxWorkspace workspace;
    private final HandOver hand;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.PRODUCT_COMPARISON.label());
    private final ExpectationBar bar;
    private final Label verdict = new Verdict();
    private final ComparisonTable table;
    private final ShareRoom room;
    private final ProductPane chosen;
    private final PayoffView payoff;
    private final VBox left = new VBox(), right = new VBox(), apart = new VBox();
    private final Companion more = new Companion(this, apart);
    private final ContextMenu offered = new ContextMenu();
    private final PauseTransition soon = new PauseTransition(SHARE_PAUSE);
    private final List<Subscription> subscriptions;
    private final Presentable presentation = new ComparisonPresentation(this);

    private Instrument share;
    private Said said;
    /** What was found or worked out last, whose expectation and prices everything is measured with, and for what. */
    private Result frame;
    private Said frameFor;
    private Instant frameAt, frameAsked;
    /** The search for suggestions and its answer. */
    private Request searched;
    private Result found;
    private Subscription running = () -> { };
    private final Map<String, Known> known = new HashMap<>();
    /** Products whose figures nobody can work out, and why. */
    private final Map<String, String> unknown = new HashMap<>();
    /** What the user does not want to see here; what he looked at in the search windows last. */
    private final Set<String> away = new HashSet<>(), lookedAt = new HashSet<>();
    private final Map<String, Integer> colours = new LinkedHashMap<>();
    private List<DerivativeTerms> suggestions = List.of();
    private List<Place> places = List.of();
    private List<Compared> worked = List.of();
    private String front = "", pastOf = "";
    private VolatilityProfile usual;
    private Instant since = Instant.MIN;
    /** The user has put the products together himself; the window has begun with this share. */
    private boolean arranged, begun;
    private boolean searching, valuing, waiting, closed;
    /** Nobody was logged in when the window asked last. */
    private boolean offline;
    private String trouble = "";
    private long asks, values;

    public ComparisonView(FinderDesk desk, FxWorkspace workspace, String panelId) {
        this.desk = desk;
        this.workspace = workspace;
        hand = new HandOver(desk, workspace, text -> bar().state(false, text, ""));
        getStyleClass().add("finder");
        setId("comparison-" + panelId);
        bar = new ExpectationBar(null, desk, new ExpectationBar.Wishes() {
            @Override public void expect(Opinion opinion) {
                if (share != null) desk.say(share, opinion);
            }

            @Override public void everything() {
                if (share != null) desk.endErrand(share);
            }
        });
        bar.offerChart(false);
        table = new ComparisonTable(new ComparisonTable.Wishes() {
            @Override public void choose(String key) {
                ComparisonView.this.choose(key);
            }

            @Override public void remove(String key) {
                ComparisonView.this.remove(key);
            }

            @Override public void add(Node below) {
                offer(below);
            }

            @Override public void open(String key) {
                product(key).ifPresent(product -> hand.chart(product, share));
            }
        });
        table.setOnDrag(key -> places.stream().filter(place -> place.key().equals(key)).findFirst().map(place -> InstrumentTransfer.byId(key, place.terms().product().label())));
        chosen = new ProductPane(hand, this::openMore);
        payoff = new PayoffView(desk.context().worker(), desk.context().trading().derivatives());
        payoff.setOnWorked(this::worked);
        payoff.setOnPick(this::choose);
        payoff.setOnRelease(this::remove);
        verdict.setId("comparison-verdict");
        verdict.getStyleClass().add("comparison-verdict");
        verdict.setWrapText(true);
        verdict.managedProperty().bind(verdict.visibleProperty());
        room = new ShareRoom(desk, "Zu welcher Aktie willst du Produkte vergleichen?", table, this::share);
        room.setOnProduct(this::changed);
        menus();
        VBox.setVgrow(room, Priority.ALWAYS);
        VBox.setVgrow(payoff, Priority.ALWAYS);
        HBox.setHgrow(left, Priority.ALWAYS);
        for (VBox side : List.of(left, right)) side.setMinSize(0, 0);
        right.getStyleClass().add("beside");
        apart.getStyleClass().addAll("search-popup", "finder", "finder-more-popup");
        HBox middle = new HBox(left, right);
        middle.setMinSize(0, 0);
        setTop(bar);
        setCenter(middle);
        soon.setOnFinished(event -> ask());
        widthProperty().addListener((observable, before, now) -> arrange());
        heightProperty().addListener((observable, before, now) -> arrange());
        sceneProperty().addListener((observable, before, scene) -> {
            if (scene == null || !waiting) return;
            waiting = false;
            if (share == null) return;
            look();
            ask();
        });
        addEventFilter(MouseEvent.MOUSE_ENTERED, event -> refreshWhenOld());
        subscriptions = List.of(desk.onChange(this::changed), desk.onLook(this::changed), desk.links().onChange(link -> Platform.runLater(this::linked)),
                Offline.follow(bank(), this::login));
        arrange();
        words();
    }

    private ExpectationBar bar() {
        return bar;
    }

    private ConnectionController bank() {
        return desk.context().connection();
    }

    /** What the bank could not be asked while nobody was logged in is asked for as soon as somebody is. */
    private void login() {
        if (!offline || trouble.isEmpty() || searching || valuing || closed || share == null) return;
        if (Offline.is(bank())) show();
        else refresh();
    }

    /** Which product is the best for what: one line in a low window, at most two in others; the tooltip has all of it. */
    private final class Verdict extends Label {
        private static final double LINE = 25, LINES = 40;

        @Override protected double computePrefHeight(double width) {
            return Math.min(super.computePrefHeight(width), ComparisonView.this.getHeight() < LOW ? LINE : LINES);
        }

        @Override protected double computeMinHeight(double width) {
            return computePrefHeight(width);
        }

        @Override protected double computeMaxHeight(double width) {
            return computePrefHeight(width);
        }

        @Override protected double computeMinWidth(double height) {
            return 0;
        }
    }

    /** What a share is chosen with while the window has none. */
    public void offerSearch(Node field) {
        room.offer(field);
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    // ── The share ───────────────────────────────────────────────

    /** The security the window is about; a product is compared with others on the same underlying. */
    public void follow(Instrument instrument) {
        room.follow(instrument);
    }

    public Instrument share() {
        return share;
    }

    private void share(Instrument next) {
        boolean first = share == null;
        share = next;
        title.set(next == null ? PanelKind.PRODUCT_COMPARISON.label() : PanelKind.PRODUCT_COMPARISON.label() + " – " + next.name());
        asks++;
        values++;
        running.close();
        running = () -> { };
        searching = valuing = arranged = begun = waiting = false;
        frame = null;
        frameFor = null;
        found = null;
        searched = null;
        known.clear();
        unknown.clear();
        away.clear();
        lookedAt.clear();
        colours.clear();
        suggestions = List.of();
        places = List.of();
        front = "";
        trouble = "";
        usual = null;
        pastOf = "";
        offered.hide();
        more.hide();
        payoff.show(null);
        table.show(List.of(), "");
        chosen.clear();
        say(List.of());
        if (next == null) {
            soon.stop();
            words();
            bar.state(false, "", "");
            return;
        }
        room.loading("Passende Produkte werden gesucht …");
        waiting = getScene() == null;
        if (waiting) return;
        look();
        if (first) ask();
        else later(SHARE_PAUSE);
    }

    /** What the user wants to give up has got its terms. */
    private void linked() {
        Errand errand = closed || share == null ? null : desk.errand(share);
        if (errand != null && errand.replaced() != null && places.stream().noneMatch(place -> place.why() == Why.REPLACED) && replaced(errand).isPresent()) changed();
    }

    private Optional<DerivativeTerms> replaced(Errand errand) {
        return errand == null || errand.replaced() == null ? Optional.empty() : desk.links().find(ProductLinks.instrument(errand.replaced())).terms();
    }

    // ── What stands beside each other ───────────────────────────

    private Said said() {
        return new Said(desk.opinion(share), desk.suggestions(share).currency(), desk.profile());
    }

    /** Something is different: here, in one of the search windows or in "Mein Handel". */
    private void changed() {
        if (closed || share == null) return;
        // A window nobody sees catches up when it is seen.
        waiting = getScene() == null;
        if (waiting) return;
        look();
        later(WORD_PAUSE);
    }

    /** Puts together what is to be shown out of everything that is known by now. */
    private void look() {
        Said now = said();
        if (!now.equals(said)) {
            said = now;
            found = null;
            searched = null;
            unknown.clear();
        }
        desk.lately(share).ifPresent(answer -> learn(answer, answer.at()));
        if (found == null) desk.remembered(desk.suggestions(share)).filter(answer -> answer.at() != null).ifPresent(answer -> {
            found = answer;
            learn(answer, answer.at());
        });
        List<Held> looked = desk.looked(share);
        String turned = "";
        for (Held each : looked) {
            // Whoever turns to a product again wants to see it again.
            if (!lookedAt.contains(each.key()) && (away.remove(each.key()) || begun)) turned = each.key();
        }
        begun = true;
        lookedAt.clear();
        looked.forEach(each -> lookedAt.add(each.key()));
        suggest();
        List<Place> own = own(looked);
        places = Lineup.of(own, arranged ? List.of() : suggestions, away, colours);
        if (places.isEmpty() && arranged) {
            arranged = false;
            away.clear();
            places = Lineup.of(own, suggestions, away, colours);
        }
        colours.clear();
        places.forEach(place -> colours.put(place.key(), place.slot()));
        if (!turned.isEmpty() && place(turned).isPresent()) front = turned;
        if (place(front).isEmpty() && !front.equals(ProductFamily.SHARE.name())) front = places.isEmpty() ? "" : places.getFirst().key();
        show();
    }

    /** What is there because of the user. */
    private List<Place> own(List<Held> looked) {
        List<Place> own = new ArrayList<>();
        replaced(desk.errand(share)).ifPresent(terms -> own.add(new Place(terms, -1, Why.REPLACED)));
        desk.held(share).forEach(held -> own.add(new Place(held.product().answer().terms(), held.slot(), Why.HELD)));
        room.product().filter(terms -> ProductFamily.of(terms.type()).isPresent()).ifPresent(terms -> own.add(new Place(terms, -1, Why.OPENED)));
        looked.forEach(each -> own.add(new Place(each.product().answer().terms(), each.slot(), Why.LOOKED)));
        return own;
    }

    /** Takes over what a search or a valuation has found out for what the user expects now. */
    private void learn(Result answer, Instant asked) {
        if (answer.expectation() == null || answer.inputs() == null) return;
        Instant at = answer.at() == null ? asked : answer.at();
        for (FittingProduct product : answer.all()) {
            // The newer price stays, and nobody asks again before it is time to.
            known.merge(product.product().key(), new Known(product, said, at, asked), (before, next) -> !before.said().equals(said) || !before.at().isAfter(at) ? next
                    : before.asked().isBefore(asked) ? new Known(before.product(), said, before.at(), asked) : before);
        }
        if (frame == null || !said.equals(frameFor) || !asked.isBefore(frameAsked)) {
            frame = answer;
            frameFor = said;
            frameAt = at;
            frameAsked = asked;
        }
    }

    /** All kinds that were looked at, each with its products; the search of this window counts first. */
    private Map<ProductFamily, List<FittingProduct>> kinds() {
        Request request = desk.suggestions(share);
        Map<ProductFamily, List<FittingProduct>> kinds = new LinkedHashMap<>();
        Stream.concat(Stream.ofNullable(found), desk.lately(share).stream()).filter(answer -> request.limits().equals(answer.request().limits()) && request.issuer().equals(answer.request().issuer()))
                .forEach(answer -> answer.products().forEach((family, products) -> kinds.computeIfAbsent(family, ignored -> products.stream().filter(product -> product.answer().suitable()).toList())));
        kinds.values().removeIf(List::isEmpty);
        return kinds;
    }

    /** What may fill up: the best of every kind, and when all kinds were looked at others that really differ from it. */
    private void suggest() {
        Map<ProductFamily, List<FittingProduct>> kinds = kinds();
        // What was suggested before stays until there is something else.
        if (kinds.isEmpty()) return;
        List<FittingProduct> best = new ArrayList<>();
        kinds.values().forEach(products -> best.add(products.getFirst()));
        if (found != null && found.finished()) kinds.values().forEach(products -> VariedChoice.of(products, Lineup.FILLED).stream().filter(product -> !best.contains(product)).forEach(best::add));
        suggestions = best.stream().map(product -> product.answer().terms()).toList();
    }

    private Optional<Place> place(String key) {
        return places.stream().filter(place -> place.key().equals(key)).findFirst();
    }

    /** A product with the figures that are known last; the share itself too. */
    private Optional<FittingProduct> product(String key) {
        if (key.equals(ProductFamily.SHARE.name())) return Optional.ofNullable(frame).map(Result::share);
        if (known.containsKey(key)) return Optional.of(known.get(key).product());
        return Stream.concat(desk.held(share).stream(), desk.looked(share).stream()).filter(each -> each.key().equals(key)).findFirst().map(Held::product);
    }

    // ── Showing it ──────────────────────────────────────────────

    private void show() {
        words();
        if (places.isEmpty()) {
            nothing();
            table.show(List.of(), "");
            payoff.show(null);
            chosen.clear();
        } else {
            room.content();
            table.show(columns(), front);
            picture();
            background();
        }
        arrange();
        state();
    }

    /** There is no product at all: the search goes on, has failed, or found nothing. */
    private void nothing() {
        if (searching || searched == null) {
            room.loading("Passende Produkte werden gesucht …");
            return;
        }
        if (!trouble.isEmpty()) {
            if (Offline.is(bank())) Offline.show(room.nothing(""), bank(), "Produkte zum Vergleichen");
            else room.nothing("").show(Icons.ALERT, trouble).action(AGAIN, this::refresh);
            return;
        }
        EmptyState empty = room.nothing("Zu dieser Erwartung ist nichts Passendes zu finden.")
                .reason(found == null ? null : String.join("\n", found.gaps().stream().map(gap -> gap.family().plural() + ": " + gap.reason()).distinct().toList()));
        if (!desk.issuer().isEmpty()) empty.action("Alle Emittenten", () -> desk.issuer(""));
        else empty.action(AGAIN, this::refresh);
    }

    private void words() {
        bar.setDisable(share == null);
        Opinion opinion = share == null ? Opinion.usual(Expectation.View.RISES) : desk.opinion(share);
        boolean fits = frame != null && said().equals(frameFor);
        bar.show(opinion, fits ? frame.expectation() : null, frame == null ? null : frame.inputs().underlyingPrice().value(), frame == null ? "" : frame.unit());
        bar.errand(share == null ? null : desk.errand(share));
    }

    private void state() {
        if (searching && found != null) bar.state(found);
        else if (searching || valuing) bar.state(true, "", "Die Preise werden geholt");
        else if (!trouble.isEmpty()) bar.state(false, places.isEmpty() ? "" : "Nicht aktuell", trouble);
        else if (frame != null) bar.state(places.stream().map(place -> known.get(place.key())).filter(java.util.Objects::nonNull).map(Known::at).min(java.util.Comparator.naturalOrder()).orElse(frameAt), "");
        else bar.state(false, "", "");
    }

    private List<Column> columns() {
        AnswerText words = frame == null ? null : AnswerText.of(frame, desk.today()).orElse(null);
        List<Column> columns = new ArrayList<>();
        for (Place place : places) {
            DerivativeTerms terms = place.terms();
            ProductNames.Brief brief = ProductNames.brief(terms);
            FittingProduct product = known.containsKey(place.key()) ? known.get(place.key()).product() : null;
            String how = switch (place.why()) {
                case REPLACED -> "Dein Schein";
                case SUGGESTED -> "Vorschlag";
                case HELD, OPENED, LOOKED -> "";
            };
            columns.add(new Column(place.key(), place.slot(), brief.kind().isEmpty() ? ProductFamily.of(terms.type()).map(ProductFamily::label).orElse(terms.type().label()) : brief.kind(), brief.figures(),
                    terms.product().wkn().isBlank() ? terms.product().key() : terms.product().wkn(), how, brief.whole() + "\n" + said(terms.product().wkn(), terms.issuer(), how),
                    product == null || words == null ? "" : String.join("\n", words.doubts(product)), product != null && !product.answer().suitable(), places.size() > 1, unknown.getOrDefault(place.key(), "")));
        }
        if (frame != null && frame.share() != null) {
            columns.add(new Column(ProductFamily.SHARE.name(), Compared.SHARE, share.isIndex() ? "Der Index selbst" : "Die Aktie selbst", share.name(), "", "", "Zum Vergleich: dasselbe Geld ohne Produkt dazwischen.", "", false, false, ""));
        }
        return columns;
    }

    private static String said(String... parts) {
        return String.join(" · ", Stream.of(parts).filter(part -> !part.isBlank()).toList());
    }

    /** Everything is worked out for the same expectation and the same price of the share, for the picture and the table at once. */
    private void picture() {
        if (frame == null) {
            payoff.show(null);
            return;
        }
        List<Wanted> wanted = new ArrayList<>();
        for (Place place : places) {
            Optional<FittingProduct> now = frame.all().stream().filter(product -> product.product().key().equals(place.key())).findFirst();
            if (now.isEmpty() && unknown.containsKey(place.key())) continue;
            now.or(() -> product(place.key())).ifPresent(product -> wanted.add(new Wanted(place.key(), ProductNames.brief(place.terms()).whole(), place.slot(), place.key().equals(front),
                    places.size() > 1, product.answer(), now.isPresent())));
        }
        if (frame.share() != null) {
            wanted.add(new Wanted(ProductFamily.SHARE.name(), share.isIndex() ? "Der Index selbst" : "Die Aktie selbst", Compared.SHARE, front.equals(ProductFamily.SHARE.name()), false, frame.share().answer(), true));
        }
        payoff.show(PayoffView.Subject.of(frame, wanted, place(front).map(Place::terms).orElse(null), desk.today()));
    }

    /** What the picture has worked out stands in the table too, with what follows from it. */
    private void worked(List<Compared> products) {
        worked = products;
        fill();
    }

    private void fill() {
        AnswerText words = frame == null || worked.isEmpty() ? null : AnswerText.of(frame, desk.today()).orElse(null);
        if (words == null) {
            table.fill(ComparisonSheet.EMPTY);
            say(List.of());
            chosen.clear();
            return;
        }
        table.fill(ComparisonSheet.of(worked, words, frame.unit(), usual, desk.today()));
        say(ComparisonText.of(worked.stream().filter(each -> each.slot() != Compared.SHARE).map(ComparisonView::side).toList(),
                worked.stream().filter(each -> each.slot() == Compared.SHARE).findFirst().map(each -> new ComparisonText.Side(share.isIndex() ? "der Index selbst" : "die Aktie selbst", each.purchase().answer())).orElse(null)));
        chosen(words);
    }

    private static ComparisonText.Side side(Compared product) {
        return new ComparisonText.Side(product.name(), product.purchase().answer());
    }

    private void say(List<String> sentences) {
        verdict.setVisible(!sentences.isEmpty());
        verdict.setText(String.join(" ", sentences));
        Tooltip tip = new Tooltip(String.join("\n", sentences));
        tip.setWrapText(true);
        tip.setMaxWidth(480);
        verdict.setTooltip(sentences.isEmpty() ? null : tip);
    }

    /** The product in the foreground in words, with what can be done with it. */
    private void chosen(AnswerText words) {
        Compared shown = worked.stream().filter(each -> each.key().equals(front)).findFirst().orElse(null);
        FittingProduct product = shown == null ? null : product(front).orElse(null);
        if (product == null) {
            chosen.clear();
            return;
        }
        FittingProduct now = new FittingProduct(product.family(), shown.purchase().answer(), product.checks(), product.page());
        chosen.show(ProductRow.of(now), share, words);
        hand.prepare(now, share);
    }

    /** How much the share usually fluctuates, once for every share. */
    private void background() {
        if (frame == null || frame.unit().isEmpty()) return;
        String about = share.id() + "|" + frame.unit();
        if (about.equals(pastOf)) return;
        pastOf = about;
        desk.past().fluctuation(share, frame.currency(), profile -> {
            if (closed || !about.equals(pastOf)) return;
            usual = profile;
            fill();
        });
    }

    // ── What the user does ──────────────────────────────────────

    private void choose(String key) {
        if (key.equals(front) || share == null) return;
        front = key;
        show();
        fill();
    }

    /** From now on the products are the user's own: what was suggested stays, because he left it there. */
    private void own(String without) {
        arranged = true;
        desk.hold(share, places.stream().filter(place -> place.why() == Why.SUGGESTED && !place.key().equals(without))
                .flatMap(place -> product(place.key()).map(product -> new Held(product, place.slot())).stream()).toList());
    }

    private void remove(String key) {
        Place place = place(key).orElse(null);
        if (place == null || places.size() < 2) return;
        if (key.equals(front)) {
            int at = places.indexOf(place);
            front = places.get(at + 1 < places.size() ? at + 1 : at - 1).key();
        }
        away.add(key);
        own(key);
        if (place.why() == Why.HELD) desk.letGo(share, key);
        changed();
    }

    private void add(FittingProduct product) {
        String key = product.product().key();
        int slot = Lineup.free(colours.values());
        away.remove(key);
        own("");
        front = key;
        if (desk.roomToHold(share)) desk.hold(share, product, slot);
        else desk.look(product.family().finder().orElse(FinderKind.CERTIFICATES), share, product, slot);
        changed();
    }

    private void keep() {
        place(front).filter(place -> place.why() != Why.HELD).ifPresent(place -> product(front).ifPresent(product -> desk.hold(share, product, place.slot())));
    }

    private void menus() {
        MenuItem keep = new MenuItem(KEEP), remove = new MenuItem(TAKE_AWAY);
        keep.setId("comparison-keep");
        keep.setOnAction(event -> keep());
        remove.setId("comparison-remove");
        remove.setOnAction(event -> remove(front));
        table.setMenu(new ProductMenu(desk, hand, PanelKind.PRODUCT_COMPARISON, table, chosen::row, () -> share, List.of(
                new ProductMenu.Own(keep, row -> {
                    boolean kept = place(front).filter(place -> place.why() == Why.HELD).isPresent();
                    keep.setVisible(!kept);
                    keep.setDisable(!row.buyable() || !desk.roomToHold(share));
                }), new ProductMenu.Own(remove, row -> remove.setDisable(!row.buyable() || places.size() < 2)))));
    }

    /** What else could stand here: the best of the kinds that are missing, and the way to all the others. */
    private void offer(Node below) {
        if (offered.isShowing()) {
            offered.hide();
            return;
        }
        if (share == null) return;
        // Whoever has put the products together himself may not have been given any suggestions so far.
        if (found == null && !searching) search(desk.suggestions(share));
        offerings();
        offered.show(below, Side.BOTTOM, 0, 2);
    }

    private void offerings() {
        List<MenuItem> items = new ArrayList<>();
        if (places.size() >= Lineup.MOST) items.add(idle("Mehr als fünf Produkte passen nicht nebeneinander"));
        else {
            Set<FittingProduct> more = new java.util.LinkedHashSet<>();
            Map<ProductFamily, List<FittingProduct>> kinds = kinds();
            kinds.values().forEach(products -> more.add(products.getFirst()));
            kinds.values().forEach(products -> more.addAll(VariedChoice.of(products, Lineup.FILLED)));
            more.stream().filter(product -> places.stream().noneMatch(place -> place.terms().product().sameInstrument(product.product()))).limit(MOST_OFFERED).forEach(product -> {
                MenuItem item = new MenuItem(ProductNames.brief(product.answer().terms()).whole() + ": " + AnswerText.signed(product.answer().atTarget().result()) + " am Ziel");
                item.setMnemonicParsing(false);
                item.setOnAction(event -> add(product));
                items.add(item);
            });
            if (searching) items.add(idle("Weitere werden gesucht …"));
        }
        if (!items.isEmpty()) items.add(new SeparatorMenuItem());
        for (FinderKind finder : FinderKind.values()) {
            MenuItem browse = new MenuItem(finder.label() + " durchsuchen …");
            browse.setOnAction(event -> workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(finder == FinderKind.WARRANTS ? PanelKind.WARRANTS : PanelKind.CERTIFICATES, share, null)));
            items.add(browse);
        }
        offered.getItems().setAll(items);
    }

    private static MenuItem idle(String text) {
        MenuItem item = new MenuItem(text);
        item.setDisable(true);
        return item;
    }

    // ── Asking ──────────────────────────────────────────────────

    private void later(Duration pause) {
        soon.setDuration(pause);
        soon.playFromStart();
    }

    /** All prices anew. */
    public void refresh() {
        if (share == null) return;
        since = desk.clock().instant();
        searched = null;
        trouble = "";
        unknown.clear();
        ask();
    }

    private void refreshWhenOld() {
        if (share != null && !searching && !valuing && frame != null && old(frameAsked)) refresh();
    }

    private boolean old(Instant at) {
        return at.isBefore(since) || at.plus(FRESH).isBefore(desk.clock().instant());
    }

    private void ask() {
        soon.stop();
        if (closed || share == null) return;
        waiting = getScene() == null;
        if (waiting) return;
        offline = Offline.is(bank());
        Request request = desk.suggestions(share);
        if (!arranged && places.stream().filter(place -> place.why() != Why.SUGGESTED && place.why() != Why.LOOKED).count() < 2 && !request.equals(searched)) search(request);
        value();
        show();
    }

    /** Looks for suggestions, unless what was found for the same question a moment ago will do. */
    private void search(Request request) {
        searched = request;
        running.close();
        running = () -> { };
        long wanted = ++asks;
        Optional<Result> before = desk.remembered(request).filter(answer -> answer.at() != null && !old(answer.at()));
        searching = before.isEmpty();
        if (searching) running = desk.products().search(request, answer -> Platform.runLater(() -> {
            if (!closed && wanted == asks) heard(request, answer);
        }));
        else heard(request, before.get());
    }

    private void heard(Request request, Result answer) {
        searching = !answer.finished();
        trouble = answer.state() == State.FAILED ? answer.message().isEmpty() ? "Die Suche hat nicht geklappt." : answer.message() : "";
        if (answer.expectation() != null && !request.currency().isEmpty()) {
            // The levels are known in the currency of the share now, the question is the same.
            desk.settle(share, answer.expectation());
            said = said();
            searched = desk.suggestions(share);
        }
        if (answer.state() == State.DONE) desk.remember(desk.suggestions(share), answer);
        if (answer.expectation() != null) {
            found = answer;
            learn(answer, answer.at() == null ? desk.clock().instant() : answer.at());
        }
        look();
        if (offered.isShowing()) offerings();
        if (answer.finished()) value();
    }

    /** The prices of what the user has chosen, as far as they are not known for what he expects now. */
    private void value() {
        if (valuing || closed || share == null || getScene() == null) return;
        List<Place> own = places.stream().filter(place -> place.why() != Why.SUGGESTED).toList();
        if (own.isEmpty() || own.stream().allMatch(place -> unknown.containsKey(place.key()) || fresh(known.get(place.key())))) return;
        List<Picked> picked = own.stream().map(place -> product(place.key()).map(product -> Picked.of(product, known.containsKey(place.key()) ? known.get(place.key()).at() : null)).orElseGet(() -> Picked.of(place.terms()))).toList();
        Request request = desk.suggestions(share);
        Said asked = said;
        valuing = true;
        long wanted = ++values;
        desk.context().worker().execute(() -> {
            Result answer;
            try {
                answer = desk.products().value(request, picked);
            } catch (RuntimeException unanswered) {
                answer = new Result(request, State.FAILED, null, Map.of(), null, List.of(), null, "", 0, 0, unanswered.getMessage() == null ? "Der Broker hat nicht geantwortet." : unanswered.getMessage(), null);
            }
            Result valued = answer;
            Platform.runLater(() -> {
                if (closed || wanted != values) return;
                valuing = false;
                if (asked.equals(said())) valued(valued, own);
                else value();
            });
        });
    }

    private boolean fresh(Known product) {
        return product != null && product.said().equals(said) && !old(product.asked());
    }

    private void valued(Result answer, List<Place> own) {
        if (answer.expectation() != null && !answer.request().currency().isEmpty()) {
            desk.settle(share, answer.expectation());
            said = said();
        }
        learn(answer, desk.clock().instant());
        trouble = answer.state() == State.FAILED ? answer.message() : trouble;
        List<Gap> gaps = new ArrayList<>(answer.gaps());
        for (Place place : own) {
            if (answer.all().stream().anyMatch(product -> product.product().key().equals(place.key()))) {
                unknown.remove(place.key());
                continue;
            }
            // The reasons come kind by kind, in the order the products were asked for.
            Optional<Gap> gap = gaps.stream().filter(each -> ProductFamily.of(place.terms().type()).filter(each.family()::equals).isPresent()).findFirst();
            gap.ifPresent(gaps::remove);
            unknown.put(place.key(), gap.map(Gap::reason).orElse(answer.message().isEmpty() ? "Lässt sich mit den bekannten Angaben nicht berechnen." : answer.message()));
        }
        look();
        // Something may have been added meanwhile.
        value();
    }

    // ── Room ────────────────────────────────────────────────────

    /** The picture stands beside the table, in a high window below it, and otherwise opens from a button. */
    private void arrange() {
        double width = getWidth(), height = getHeight(), needed = table.wholeWidth(Math.max(3, places.size()));
        boolean beside = width >= needed + PICTURE && height >= LEAST_BESIDE, below = !beside && height >= BELOW;
        List<Node> first = new ArrayList<>(List.of(verdict, room, chosen));
        if (below) first.add(payoff);
        // The table would push it out otherwise: it can be scrolled, the picture cannot.
        payoff.setMinHeight(below ? Math.round(height * 0.34) : 0);
        payoff.setPrefHeight(below ? payoff.getMinHeight() : Region.USE_COMPUTED_SIZE);
        VBox.setVgrow(payoff, below ? Priority.NEVER : Priority.ALWAYS);
        settle(left, first);
        settle(right, beside ? List.of(payoff) : List.of());
        settle(apart, beside || below ? List.of() : List.of(payoff));
        right.setVisible(beside);
        right.setManaged(beside);
        double picture = Math.round(Math.max(PICTURE, Math.min(WIDEST_PICTURE, Math.min(width - needed, width * 0.42))));
        right.setMinWidth(picture);
        right.setPrefWidth(picture);
        right.setMaxWidth(picture);
        if (beside || below) more.hide();
        chosen.low(height < LOW);
        chosen.offerMore(!beside && !below);
        bar.low(height > 0 && height < VERY_LOW);
    }

    private static void settle(Pane place, List<Node> parts) {
        if (!place.getChildren().equals(parts)) place.getChildren().setAll(parts);
    }

    private void openMore(Node button) {
        if (more.isShowing()) {
            more.hide();
            return;
        }
        if (frame == null) return;
        apart.setPrefWidth(APART_WIDTH);
        apart.applyCss();
        more.show(button, APART_WIDTH, apart.prefHeight(APART_WIDTH));
    }

    /** Brings the picture into view where the window has no room for it; gives whether it had to open it. */
    boolean reveal() {
        if (apart.getChildren().isEmpty() || more.isShowing()) return false;
        openMore(chosen.moreButton());
        return more.isShowing();
    }

    /** Closes what {@link #reveal} has opened. */
    void conceal() {
        more.hide();
    }

    /** What the window's menu offers besides the common entries. */
    public List<MenuItem> options() {
        MenuItem csv = ExportActions.item("Als CSV exportieren …", () -> CsvExportDialog.export(ExportActions.window(this), title.get(), this::sheet)),
                print = ExportActions.item("Drucken …", () -> {
                    CsvTable sheet = sheet();
                    PrintPreview.show(ExportActions.window(this), title.get(), area -> PrintPages.table(title.get(), sheet, area));
                });
        for (MenuItem item : List.of(csv, print)) item.setDisable(table.sheet().lines().isEmpty());
        return List.of(TraderProfilePane.menuItem(desk.context().research(), bar), new SeparatorMenuItem(), csv, print);
    }

    /** The table as it is shown, for a file or for paper. */
    private CsvTable sheet() {
        List<Column> columns = table.columns();
        List<String> heads = new ArrayList<>(List.of(share == null ? "" : share.name()));
        columns.forEach(column -> heads.add(column.name()));
        List<List<String>> rows = new ArrayList<>();
        for (ComparisonSheet.Line line : table.sheet().lines()) {
            List<String> row = new ArrayList<>(List.of(line.name()));
            columns.forEach(column -> row.add(line.cells().containsKey(column.key()) ? line.cells().get(column.key()).whole() : null));
            rows.add(row);
        }
        return new CsvTable(heads, rows);
    }

    /** What the window shows besides text, for the advisors. */
    public Presentable presentable() {
        return presentation;
    }

    /** Whether what the window is about to show is still on its way. */
    boolean loading() {
        return share != null && (places.isEmpty() ? searching || searched == null : valuing || !payoff.settled());
    }

    // ── For the advisors and for tests ──────────────────────────

    ComparisonTable table() {
        return table;
    }

    PayoffView payoff() {
        return payoff;
    }

    ProductPane chosen() {
        return chosen;
    }

    ExpectationBar sentence() {
        return bar;
    }

    String verdict() {
        return verdict.isVisible() ? verdict.getText() : "";
    }

    ContextMenu offered() {
        return offered;
    }

    /** Whether nothing is on its way any more. */
    boolean settled() {
        return share != null && !waiting && !searching && !valuing && soon.getStatus() != javafx.animation.Animation.Status.RUNNING && payoff.settled();
    }

    @Override public void close() {
        closed = true;
        soon.stop();
        running.close();
        subscriptions.forEach(Subscription::close);
        room.close();
        chosen.close();
        payoff.close();
        offered.hide();
        more.hide();
    }
}
