package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.finder.AnswerText;
import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.application.volatility.Volatilities;
import com.aresstack.aitrader.application.volatility.VolatilityPicture;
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
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.animation.PauseTransition;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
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
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The warrant that fits the fallen share: the best one for a recovery to the price before the fall, with what it would
 * bring there, at the stop, and when nothing happens; how many pieces of it suit the user, and whether warrants are dear
 * after the fall. Only the fall the user looks at is searched for.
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

        /** Whether there is a practice account. */
        boolean practises();

        /** Fills in an order for the practice account; nothing is sent. */
        void practise(FittingProduct product, Pullback pullback);

        /** How much the share fluctuates and how much is expected. */
        void fluctuation(Pullback pullback);
    }

    /**
     * What was searched for. A running price changes none of it; a better known time after more similar falls and
     * another "Mein Handel" do.
     */
    private record Asked(RecoveryAim aim, TraderProfile trader) {
        /** From this part of the time on another one leads to other warrants. */
        private static final double NOTICEABLE = 0.1;

        boolean answers(RecoveryAim now, TraderProfile user) {
            int days = aim.expectation().days();
            return trader.equals(user) && Math.abs(now.expectation().days() - days) <= days * NOTICEABLE;
        }
    }

    private final PullbackDesk desk;
    private final Acts acts;
    private final Label title = PullbackUi.title("Passender Schein");
    private final ProgressIndicator busy = new ProgressIndicator();
    private final IconButton all = AdvisorMay.press(new IconButton(Icons.WARRANT, "Alle Scheine auf diese Aktie"));
    private final IconButton more = new IconButton(Icons.MORE, "Was kann ich mit diesem Schein tun?");
    private final Hyperlink name = new Hyperlink();
    private final Label figures = PullbackUi.wrapped("", "caption");
    private final GridPane outcomes = new GridPane();
    private final Label pieces = PullbackUi.whole("");
    private final Button practise = new Button("Üben");
    private final HBox purchase = new HBox(8, pieces, PullbackUi.space(), practise);
    private final Hyperlink dear = PullbackUi.link("", this::whyDear);
    private final Label dearness = PullbackUi.wrapped("", "caption");
    private final VBox warnings = new VBox(1);
    private final Label message = PullbackUi.wrapped("", "caption");
    private final Hyperlink start = PullbackUi.link("Trotzdem suchen", this::search);
    private final PauseTransition looking = new PauseTransition(LOOKING);

    private PullbackCase shown;
    private String about = "";
    private RecoveryAim aim;
    /** Null before the first search for this fall. */
    private Asked asked;
    private Latest<FittingProducts.Result> running;
    private Latest<VolatilityPicture> fluctuating;
    private VolatilityPicture fluctuation;
    /** The search the product on screen comes from; null while there is none. */
    private FittingProducts.Result found;
    private Instrument product;

    ProductBox(PullbackDesk desk, Acts acts) {
        super(3);
        this.desk = desk;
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
        purchase.setAlignment(Pos.CENTER_LEFT);
        pieces.setId("pullback-product-pieces");
        Confidential.stake(pieces);
        practise.setId("pullback-product-practise");
        practise.setFocusTraversable(false);
        practise.setMinWidth(Button.USE_PREF_SIZE);
        practise.setTooltip(PullbackUi.tip("Füllt die Ordermaske im Übungskonto aus, mit Stopp und Ziel. Gesendet wird erst, wenn du es dort sagst."));
        practise.setOnAction(event -> best().ifPresent(best -> acts.practise(best, shown.pullback())));
        dear.setId("pullback-product-dear");
        AdvisorMay.press(dear);
        getChildren().addAll(head, name, figures, outcomes, purchase, dear, dearness, warnings, message, start);
    }

    /** Another stock: the product of the one before is none of this one. */
    void clear() {
        stop();
        shown = null;
        about = "";
        PullbackUi.show(this, false);
    }

    void show(PullbackCase now) {
        shown = now;
        TraderProfile user = desk.trader();
        Optional<RecoveryAim> wanted = RecoveryAim.of(now, user);
        boolean offered = wanted.isPresent() && user.preferred().derivative() && desk.services().find(FittingProducts.class).isPresent();
        PullbackUi.show(this, offered);
        if (!offered) {
            stop();
            about = "";
            return;
        }
        Pullback pullback = now.pullback();
        String fall = pullback.isin() + "/" + pullback.span().id() + "/" + pullback.drop().worstDay();
        boolean another = !fall.equals(about);
        about = fall;
        aim = wanted.get();
        if (another) {
            stop();
            fill(null);
        }
        if (asked != null) {
            if (!asked.answers(aim, user)) search();
        } else if (pullback.verdict() != null && pullback.verdict().stance() == PullbackVerdict.Stance.AVOID) {
            looking.stop();
            PullbackUi.show(busy, false);
            say("Hier rät die Einschätzung von einem Einstieg ab, deshalb wurde kein Schein gesucht.");
            PullbackUi.show(start, true);
        } else if (another || start.isVisible()) {
            PullbackUi.show(start, false);
            PullbackUi.show(busy, true);
            say("");
            looking.playFromStart();
        }
    }

    private void stop() {
        looking.stop();
        if (running != null) running.close();
        running = null;
        if (fluctuating != null) fluctuating.close();
        fluctuating = null;
        fluctuation = null;
        asked = null;
        found = null;
        product = null;
        fluctuates();
    }

    /** Searched again for the same fall, what was found before stays until there is something better. */
    private void search() {
        FittingProducts finder = desk.services().find(FittingProducts.class).orElse(null);
        if (finder == null || shown == null || aim == null) return;
        looking.stop();
        if (running != null) running.close();
        asked = new Asked(aim, desk.trader());
        PullbackUi.show(start, false);
        PullbackUi.show(busy, true);
        if (found == null) say("");
        Pullback pullback = shown.pullback();
        FittingProducts.Request request = FittingProducts.Request.of(pullback.stock().instrument(), aim.expectation()).in(pullback.stock().currency()).of(families(asked.trader().preferred()));
        running = Latest.of(this::fill, listener -> finder.search(request, listener));
    }

    private Optional<FittingProduct> best() {
        return found == null ? Optional.empty() : found.best();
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
        if (best == null && !finished && found != null) return;
        found = best == null ? null : result;
        product = best == null ? null : ProductLinks.instrument(best.product());
        for (Node node : List.of(name, figures, outcomes, purchase, more)) PullbackUi.show(node, best != null);
        PullbackUi.show(practise, best != null && acts.practises());
        warnings.getChildren().clear();
        if (best != null) {
            DerivativeTerms terms = best.answer().terms();
            desk.services().findOr(ProductLinks.class, ProductLinks.none()).learn(product, shown.pullback().stock().instrument(), terms);
            name.setText(ProductNames.of(terms) + (best.product().wkn().isEmpty() ? "" : " (" + best.product().wkn() + ")"));
            name.setTooltip(PullbackUi.tip("Chart dieses Scheins öffnen"));
            figures.setText(figures(best.answer()));
            fill(best.answer(), result);
            pieces.setText(AnswerText.bought(best.answer()));
            pieces.setTooltip(PullbackUi.tip("So viele passen zu deinem Einsatz und deinem höchsten Verlust je Handel aus „Mein Handel“. "
                    + (best.answer().atStop().isPresent() ? "Am Stopp" : "Fällt die Aktie um zehn Prozent,") + " verlierst du etwa " + AnswerText.amount(best.answer().badCaseLoss()) + "."));
            for (ProductRules.Check check : best.broken()) {
                warnings.getChildren().add(PullbackUi.tip(PullbackUi.wrapped(check.rule().label() + ": " + check.text(), "caption"), check.rule().reason()));
            }
        }
        PullbackUi.show(warnings, !warnings.getChildren().isEmpty());
        say(best != null || result == null ? "" : !finished ? result.message() : nothing(result));
        PullbackUi.show(start, false);
        fluctuates();
        // The expected fluctuation is read from warrants too; what was just found answers most of it.
        if (finished && best != null && fluctuating == null && asked.trader().preferred() == TraderProfile.Product.WARRANT) {
            desk.services().find(Volatilities.class).ifPresent(service -> fluctuating = Latest.of(picture -> {
                fluctuation = picture;
                fluctuates();
            }, listener -> service.follow(shown.pullback().stock().instrument(), listener)));
        }
    }

    /** Whether warrants cost more after the fall than usual. Said only when they do, or when they are cheap. */
    private void fluctuates() {
        Optional<Dearness> known = found == null ? Optional.empty() : Dearness.of(fluctuation, found, desk.valuation());
        dear.setText(known.map(Dearness::headline).orElse(""));
        dear.setTooltip(known.map(said -> PullbackUi.tip(said.reason())).orElse(null));
        PullbackUi.tip(dearness, known.map(Dearness::basis).orElse("")).setText(known.map(Dearness::meaning).orElse(""));
        PullbackUi.show(dear, known.isPresent());
        PullbackUi.show(dearness, !dearness.getText().isBlank());
    }

    private void whyDear() {
        if (shown != null) acts.fluctuation(shown.pullback());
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
        if (end != null) said.add("läuft noch " + left(LocalDate.now(desk.clock()), end));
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
        RecoveryAim sought = asked.aim();
        Expectation expected = result.expectation() == null ? sought.expectation() : result.expectation();
        String when = expected.days() < 21 ? "in " + expected.days() + " Tagen" : "in " + Math.round(expected.days() / 7.0) + " Wochen";
        String currency = result.currency().isBlank() ? shown.pullback().stock().currency() : result.currency();
        String target = sought.whole() ? "Der Kurs vor dem Rückgang. " : "So weit bewegt sich diese Aktie in dieser Zeit üblicherweise. Bis zum Kurs vor dem Rückgang ist es weiter. ";
        String time = sought.measured() ? "Nach ähnlichen Rückgängen war er in der Hälfte der Fälle spätestens nach dieser Zeit wieder erreicht." : "So lange hältst du eine Position üblicherweise.";
        row(0, "Aktie " + when + " bei " + PullbackText.price(answer.atTarget().underlying().doubleValue(), currency), target + time, answer.atTarget());
        row(1, "Aktie bleibt, wo sie ist", "Am selben Tag, ohne dass sich der Kurs bewegt hat: Der Zeitwert schmilzt.", answer.unchanged());
        row(2, "Aktie fällt auf " + PullbackText.price(answer.badCase().underlying().doubleValue(), currency), answer.atStop().isPresent() ? "Verkauf am Stopp" : "Zehn Prozent tiefer", answer.badCase());
    }

    private void row(int index, String text, String meaning, ProductAnswer.Outcome outcome) {
        Label result = PullbackUi.whole(outcome.ended() ? "Totalverlust" : PullbackText.percent(outcome.percent().doubleValue() * 100), "figure", "strong");
        PullbackUi.colour(result, outcome.percent().doubleValue() * 100);
        outcomes.addRow(index, PullbackUi.tip(PullbackUi.wrapped(text), meaning), PullbackUi.tip(result, "Gewinn oder Verlust des Scheins nach Spanne und Gebühren, etwa "
                + AnswerText.signed(outcome.result()) + ". Gerechnet mit der Schwankung, die der Markt heute erwartet."));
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
