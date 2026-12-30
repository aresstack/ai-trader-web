package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.finder.ProductNames;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackVerdict;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.animation.PauseTransition;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The warrant that fits the fallen share: the best one for a recovery to the price before the fall, with what it would
 * bring there, at the stop, and when nothing happens. Only the fall the user looks at is searched for.
 */
final class ProductBox extends VBox implements AutoCloseable {
    /** Whoever only runs through the list starts no search. */
    private static final Duration LOOKING = Duration.millis(900);

    /** What can be done with a product that was found. */
    interface Acts {
        /** All products on the share. */
        void all(Pullback pullback);

        /** The product itself, e.g. its chart. */
        void open(Instrument product);

        List<MenuItem> menu(Instrument product, Node owner);
    }

    private final Supplier<Optional<FittingProducts>> search;
    private final Supplier<TraderProfile> trader;
    private final Supplier<ProductLinks> links;
    private final Clock clock;
    private final Acts acts;
    private final Label title = PullbackUi.title("Passender Schein");
    private final ProgressIndicator busy = new ProgressIndicator();
    private final IconButton all = AdvisorMay.press(new IconButton(Icons.WARRANT, "Alle Scheine auf diese Aktie"));
    private final IconButton more = new IconButton(Icons.MORE, "Was kann ich mit diesem Schein tun?");
    private final Hyperlink name = new Hyperlink();
    private final Label figures = PullbackUi.wrapped("", "caption");
    private final GridPane outcomes = new GridPane();
    private final VBox warnings = new VBox(1);
    private final Label message = PullbackUi.wrapped("", "caption");
    private final Hyperlink start = PullbackUi.link("Trotzdem suchen", this::search);
    private final PauseTransition looking = new PauseTransition(LOOKING);

    private PullbackCase shown;
    private String about = "";
    private RecoveryAim aim;
    private Latest<FittingProducts.Result> running;
    private Instrument product;

    ProductBox(Supplier<Optional<FittingProducts>> search, Supplier<TraderProfile> trader, Supplier<ProductLinks> links, Clock clock, Acts acts) {
        super(3);
        this.search = search;
        this.trader = trader;
        this.links = links;
        this.clock = clock;
        this.acts = acts;
        setId("pullback-product");
        busy.setMinSize(12, 12);
        busy.setPrefSize(12, 12);
        busy.setMaxSize(12, 12);
        all.setId("pullback-products");
        all.setOnAction(event -> {
            if (shown != null) acts.all(shown.pullback());
        });
        more.setId("pullback-product-more");
        more.setOnAction(event -> menu());
        AdvisorMay.open(more, () -> product == null ? List.of() : acts.menu(product, more));
        HBox head = new HBox(6, title, busy, PullbackUi.space(), more, all);
        head.setAlignment(Pos.CENTER_LEFT);
        name.setId("pullback-product-name");
        name.getStyleClass().add("product-name");
        name.setWrapText(true);
        name.setOnAction(event -> {
            name.setVisited(false);
            if (product != null) acts.open(product);
        });
        AdvisorMay.press(name);
        AdvisorMay.press(start);
        outcomes.setHgap(14);
        outcomes.setVgap(2);
        ColumnConstraints cases = new ColumnConstraints(), results = new ColumnConstraints();
        cases.setHgrow(Priority.ALWAYS);
        cases.setMinWidth(0);
        results.setHalignment(HPos.RIGHT);
        results.setMinWidth(GridPane.USE_PREF_SIZE);
        outcomes.getColumnConstraints().addAll(cases, results);
        looking.setOnFinished(event -> search());
        getChildren().addAll(head, name, figures, outcomes, warnings, message, start);
    }

    /** Another stock: the product of the one before is none of this one. */
    void clear() {
        stop();
        shown = null;
        about = "";
        PullbackUi.show(this, false);
    }

    void show(PullbackCase found) {
        shown = found;
        TraderProfile user = trader.get();
        Optional<RecoveryAim> wanted = RecoveryAim.of(found, user);
        boolean offered = wanted.isPresent() && user.preferred().derivative() && search.get().isPresent();
        PullbackUi.show(this, offered);
        String now = found.pullback().isin() + "/" + found.pullback().span().id() + "/" + found.pullback().drop().worstDay();
        if (!offered) {
            stop();
            about = "";
            return;
        }
        // A running price changes neither the target nor the search.
        if (now.equals(about)) return;
        about = now;
        aim = wanted.get();
        stop();
        fill(null);
        if (found.pullback().verdict() != null && found.pullback().verdict().stance() == PullbackVerdict.Stance.AVOID) {
            PullbackUi.show(busy, false);
            say("Hier rät die Einschätzung von einem Einstieg ab, deshalb wurde kein Schein gesucht.");
            PullbackUi.show(start, true);
        } else {
            looking.playFromStart();
        }
    }

    private void stop() {
        looking.stop();
        if (running != null) running.close();
        running = null;
        product = null;
    }

    private void search() {
        FittingProducts finder = search.get().orElse(null);
        if (finder == null || shown == null || aim == null) return;
        stop();
        PullbackUi.show(start, false);
        PullbackUi.show(busy, true);
        say("");
        Pullback pullback = shown.pullback();
        FittingProducts.Request request = FittingProducts.Request.of(pullback.stock().instrument(), aim.expectation()).in(pullback.stock().currency()).of(families(trader.get().preferred()));
        running = Latest.of(this::fill, listener -> finder.search(request, listener));
    }

    static ProductFamily[] families(TraderProfile.Product preferred) {
        return switch (preferred) {
            case KNOCK_OUT -> new ProductFamily[] {ProductFamily.KNOCK_OUT};
            case CERTIFICATE -> new ProductFamily[] {ProductFamily.DISCOUNT, ProductFamily.BONUS};
            default -> new ProductFamily[] {ProductFamily.WARRANT, ProductFamily.DISCOUNT_WARRANT};
        };
    }

    private void fill(FittingProducts.Result result) {
        FittingProduct best = result == null ? null : result.best().orElse(null);
        boolean finished = result != null && result.finished();
        PullbackUi.show(busy, !finished);
        product = best == null ? null : ProductLinks.instrument(best.product());
        for (Node node : List.of(name, figures, outcomes, more)) PullbackUi.show(node, best != null);
        warnings.getChildren().clear();
        if (best != null) {
            DerivativeTerms terms = best.answer().terms();
            links.get().learn(product, shown.pullback().stock().instrument(), terms);
            name.setText(ProductNames.of(terms) + (best.product().wkn().isEmpty() ? "" : " (" + best.product().wkn() + ")"));
            name.setTooltip(PullbackUi.tip("Chart dieses Scheins öffnen"));
            figures.setText(figures(best.answer()));
            fill(best.answer(), result);
            for (ProductRules.Check check : best.broken()) {
                warnings.getChildren().add(PullbackUi.tip(PullbackUi.wrapped(check.rule().label() + ": " + check.text(), "caption"), check.rule().reason()));
            }
        }
        PullbackUi.show(warnings, !warnings.getChildren().isEmpty());
        say(best != null || result == null ? "" : !finished ? result.message() : nothing(result));
        PullbackUi.show(start, false);
    }

    private static String nothing(FittingProducts.Result result) {
        if (result.state() == FittingProducts.State.FAILED && !result.message().isBlank()) return result.message();
        List<String> reasons = result.gaps().stream().map(FittingProducts.Gap::reason).filter(reason -> !reason.isBlank()).distinct().toList();
        return "Kein Schein passt zu dieser Erwartung." + (reasons.isEmpty() ? "" : " " + String.join(" ", reasons));
    }

    private void say(String text) {
        message.setText(text);
        PullbackUi.show(message, !text.isBlank());
    }

    /** "1,34 € · Hebel 6,1 · Delta 0,58 · läuft noch 8 Monate". */
    private String figures(ProductAnswer answer) {
        List<String> said = new ArrayList<>();
        if (answer.ask() != null) said.add(price(answer.ask(), answer.invested().currency()));
        if (answer.leverage() != null) said.add("Hebel " + one(answer.leverage()));
        answer.delta().ifPresent(delta -> said.add("Delta " + two(delta)));
        LocalDate end = answer.terms().valuationDate() == null ? answer.terms().maturity() : answer.terms().valuationDate();
        if (end != null) said.add("läuft noch " + left(LocalDate.now(clock), end));
        return String.join(" · ", said);
    }

    static String left(LocalDate today, LocalDate end) {
        long days = ChronoUnit.DAYS.between(today, end);
        if (days < 60) return days == 1 ? "1 Tag" : days + " Tage";
        return Math.round(days / 30.4) + " Monate";
    }

    /** "1,58 €", "0,796 €": a cheap warrant is quoted in tenths of a cent. */
    static String price(BigDecimal ask, String currency) {
        BigDecimal shown = ask.setScale(ask.compareTo(BigDecimal.ONE) >= 0 ? 2 : 3, RoundingMode.HALF_UP).stripTrailingZeros();
        String unit = PullbackText.price(0, currency).replaceFirst("^0,00", "");
        return (shown.scale() < 2 ? shown.setScale(2, RoundingMode.UNNECESSARY) : shown).toPlainString().replace('.', ',') + unit;
    }

    private static String two(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',').replace('-', '−');
    }

    private static String one(BigDecimal value) {
        return PullbackText.price(value.setScale(1, RoundingMode.HALF_UP).doubleValue()).replaceFirst("0$", "");
    }

    private void fill(ProductAnswer answer, FittingProducts.Result result) {
        outcomes.getChildren().clear();
        Expectation expected = result.expectation() == null ? aim.expectation() : result.expectation();
        String when = expected.days() < 21 ? "in " + expected.days() + " Tagen" : "in " + Math.round(expected.days() / 7.0) + " Wochen";
        String currency = result.currency().isBlank() ? shown.pullback().stock().currency() : result.currency();
        String target = aim.whole() ? "Der Kurs vor dem Rückgang. " : "So weit bewegt sich diese Aktie in dieser Zeit üblicherweise. Bis zum Kurs vor dem Rückgang ist es weiter. ";
        String time = aim.measured() ? "Nach ähnlichen Rückgängen war er in der Hälfte der Fälle spätestens nach dieser Zeit wieder erreicht." : "So lange hältst du eine Position üblicherweise.";
        row(0, "Aktie " + when + " bei " + PullbackText.price(answer.atTarget().underlying().doubleValue(), currency), target + time, answer.atTarget());
        row(1, "Aktie bleibt, wo sie ist", "Am selben Tag, ohne dass sich der Kurs bewegt hat: Der Zeitwert schmilzt.", answer.unchanged());
        row(2, "Aktie fällt auf " + PullbackText.price(answer.badCase().underlying().doubleValue(), currency), answer.atStop().isPresent() ? "Verkauf am Stopp" : "Zehn Prozent tiefer", answer.badCase());
    }

    private void row(int index, String text, String meaning, ProductAnswer.Outcome outcome) {
        Label result = PullbackUi.whole(outcome.ended() ? "Totalverlust" : PullbackText.percent(outcome.percent().doubleValue() * 100), "figure", "strong");
        PullbackUi.colour(result, outcome.percent().doubleValue() * 100);
        outcomes.addRow(index, PullbackUi.tip(PullbackUi.wrapped(text), meaning), PullbackUi.tip(result, "Gewinn oder Verlust des Scheins nach Spanne und Gebühren"));
    }

    private void menu() {
        var at = more.localToScreen(0, more.getHeight() + 2);
        if (product == null || at == null) return;
        List<MenuItem> items = acts.menu(product, more);
        if (items.isEmpty()) return;
        ContextMenu menu = new ContextMenu(items.toArray(MenuItem[]::new));
        menu.setAutoHide(true);
        menu.show(more, at.getX(), at.getY());
    }

    /** Whether a search is on its way. */
    boolean searching() {
        return isVisible() && busy.isVisible();
    }

    Optional<Instrument> product() {
        return Optional.ofNullable(product);
    }

    @Override public void close() {
        stop();
    }
}
