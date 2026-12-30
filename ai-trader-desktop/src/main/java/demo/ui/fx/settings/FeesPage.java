package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.local.cost.JsonFeeTariffSource;
import com.aresstack.aitrader.application.trading.cost.UsualOrder;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.OwnConditions;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.trading.TariffView;
import demo.ui.fx.trading.TradingText;
import demo.ui.fx.ui.KeyPage;
import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextField;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * "Gebühren": what an order costs, what the user pays differently from the bank's price list, and where the numbers come
 * from. Every window that calculates with fees goes by it.
 */
final class FeesPage extends SettingsPage {
    static final String ID = "fees";
    private static final int LEAST = 50, MOST = 100_000, STEP = 500;
    /** What comdirect takes off for whoever trades much, and what it asks of new customers; both only to begin with. */
    private static final int USUAL_DISCOUNT = 15;
    private static final BigDecimal USUAL_PRICE = new BigDecimal("3.90");
    private static final String PRICES = "https://www.comdirect.de/wertpapierhandel/konditionen.html";
    private static final String OFFER = "https://www.comdirect.de/wertpapierhandel/tradingspecials.html";
    /** After that the page asks the user to look whether the bank has changed its prices. */
    private static final Duration FRESH = Duration.ofDays(365);

    private final JsonFeeTariffSource source;
    private final Clock clock;
    private final boolean demo;
    private final Spinner<Integer> amount;
    private final UsualFees usual = new UsualFees();
    private final CheckBox discounted = new CheckBox("Rabatt auf die Ordergebühr");
    private final Spinner<Integer> discount;
    private final CheckBox flat = new CheckBox("Fester Preis je Order");
    private final TextField price = new TextField();
    private final DatePicker until = new DatePicker();
    private final SettingsSection origin;

    /**
     * @param stake what the user puts into one trade; the fees are shown for that much at first
     * @param demo  whether the windows calculate with the demo's invented fees; the page then only shows the real ones
     */
    FeesPage(JsonFeeTariffSource source, Money stake, Clock clock, boolean demo) {
        super(ID, "Gebühren", Icons.WALLET);
        this.source = source;
        this.clock = clock;
        this.demo = demo;
        OwnConditions now = demo ? OwnConditions.NONE : source.conditions();

        amount = Controls.number(LEAST, MOST, stake.amount().intValue(), STEP);
        amount.setId("fees-amount");
        discounted.setId("fees-discounted");
        discounted.setSelected(now.discount() != null);
        discount = Controls.number(1, 100, now.discount() == null ? USUAL_DISCOUNT : now.discount().intValue(), 1);
        discount.setId("fees-discount");
        flat.setId("fees-flat");
        flat.setSelected(now.flat() != null);
        price.setId("fees-price");
        price.setPrefColumnCount(5);
        price.setText(TradingText.price(now.flat() == null ? USUAL_PRICE : now.flat()));
        until.setId("fees-until");
        until.setPrefWidth(130);
        until.setPromptText("unbegrenzt");
        until.setValue(now.flatUntil());
        Confidential.stake(amount, usual);

        SettingsSection costs = section("Was eine Order kostet").help("Ordergebühr und Entgelt der Börse. Dazu kommt immer die Spanne: Der Kaufkurs liegt etwas "
                + "über dem Verkaufskurs.\n\nScheine von BNP Paribas, Morgan Stanley und Société Générale sind ab 1.000 € je Order frei. Ist einer so weit "
                + "gefallen, dass der Verkauf weniger bringt, kostet der Verkauf wieder Gebühren.\n\nBei Turbos und Knock-outs darf seit Juni 2026 keine Bank "
                + "mehr Gebühren nachlassen.");
        if (demo) costs.wide(text("Im Demo-Modus rechnen die Fenster mit erfundenen Gebühren. Hier steht, was comdirect wirklich nimmt."));
        costs.row("Order über", amount, new Label("€")).wide(usual);
        if (!demo) {
            section("Zahlst du etwas anderes?").help("Wer in einem halben Jahr mindestens 125-mal gehandelt hat, bekommt von comdirect im nächsten halben Jahr "
                            + "15 Prozent Rabatt. Neue Kunden zahlen eine Zeit lang einen festen Preis je Order, der nur in Deutschland gilt.\n\nWas die Börse nimmt, "
                            + "bleibt gleich. Für Turbos und Knock-outs gilt immer die Preisliste.")
                    .choice(discounted, discount, new Label("Prozent"))
                    .choice(flat, price, new Label("€, gilt bis"), until);
            discount.disableProperty().bind(discounted.selectedProperty().not().or(discounted.disabledProperty()));
            price.disableProperty().bind(flat.selectedProperty().not().or(flat.disabledProperty()));
            until.disableProperty().bind(price.disableProperty());
        }
        origin = section("Woher die Zahlen kommen");

        InvalidationListener entered = changed -> work();
        for (Observable field : List.of(amount.valueProperty(), discounted.selectedProperty(), discount.valueProperty(), flat.selectedProperty(),
                price.textProperty(), until.valueProperty())) {
            field.addListener(entered);
        }
        refresh();
    }

    /** Fills in what depends on whether the bank's list counts or rules of the user's own. */
    private void refresh() {
        Optional<FeeTariff> own = own();
        discounted.setDisable(own.isPresent());
        flat.setDisable(own.isPresent());
        origin.clear();
        if (!demo && !source.problem().isBlank()) origin.wide(text(source.problem()));
        origin.wide(text(own.isPresent() ? "Es gelten deine eigenen Regeln. Rabatt und fester Preis zählen dann nicht." : listed()));
        origin.row("Bei comdirect nachlesen", link("Alle Preise", PRICES), link("Angebot für Derivate", OFFER));
        if (!demo) {
            Button rules = new Button("Einzelne Regeln ändern …");
            rules.setId("fees-rules");
            rules.setOnAction(event -> TariffView.open(rules.getScene().getWindow(), source, clock, this::refresh));
            Button back = new Button("Wieder die Preisliste von comdirect nehmen");
            back.setId("fees-back");
            back.setOnAction(event -> {
                source.discardOwn();
                refresh();
            });
            if (own.isPresent()) origin.buttons(rules, back);
            else origin.buttons(rules);
        }
        work();
    }

    private Optional<FeeTariff> own() {
        return demo ? Optional.empty() : source.own();
    }

    /** Which list it is and how old. */
    private String listed() {
        FeeTariff list = source.published();
        Optional<Instant> compared = list.rules().stream().map(FeeRule::checkedAt).filter(Objects::nonNull).max(Instant::compareTo);
        String when = compared.map(at -> ". Zuletzt verglichen am " + TradingText.date(LocalDate.ofInstant(at, list.zone())) + ".").orElse(".");
        boolean old = compared.filter(at -> at.plus(FRESH).isAfter(clock.instant())).isEmpty();
        return list.source() + when + (old ? " Das ist lange her. Schau nach, ob comdirect die Preise geändert hat." : "");
    }

    private static Label text(String words) {
        Label text = new Label(words);
        text.setWrapText(true);
        text.setMinHeight(Region.USE_PREF_SIZE);
        return text;
    }

    private static Hyperlink link(String words, String address) {
        Hyperlink link = new Hyperlink(words);
        link.getStyleClass().add("settings-link");
        link.setOnAction(event -> KeyPage.open(address));
        return link;
    }

    /** What the user has entered; empty while the price is no amount. */
    private Optional<OwnConditions> entered() {
        BigDecimal off = discounted.isSelected() ? BigDecimal.valueOf(discount.getValue()) : null;
        if (!flat.isSelected()) return Optional.of(new OwnConditions(off, null, null));
        return TradingText.parse(price.getText()).filter(each -> each.signum() >= 0).map(each -> new OwnConditions(off, each, until.getValue()));
    }

    /** Works out the usual orders with what is entered, before anything is saved. */
    private void work() {
        Optional<OwnConditions> conditions = entered();
        problem(conditions.isPresent() ? "" : "Der feste Preis je Order ist kein Betrag. Schreib zum Beispiel 3,90.");
        Money order = new Money(BigDecimal.valueOf(amount.getValue()), "EUR");
        FeeTariff tariff = own().orElseGet(() -> source.publishedWith(conditions.orElse(OwnConditions.NONE)));
        usual.show(order, UsualOrder.costs(tariff, order, clock.instant()));
    }

    @Override protected boolean told() {
        return true;
    }

    @Override protected void save() {
        if (demo || own().isPresent()) return;
        entered().filter(conditions -> !conditions.equals(source.conditions())).ifPresent(source::save);
    }
}
