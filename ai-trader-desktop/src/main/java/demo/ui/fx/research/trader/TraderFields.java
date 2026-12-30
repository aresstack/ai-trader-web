package demo.ui.fx.research.trader;

import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.MultiChoiceMenu;
import demo.ui.fx.ui.Ui;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * The fields of "Mein Handel", each with its name and its explanation. The card at the edge of a window and the
 * page in the settings show the same ones, so both offer the same choices in the same words. Whoever shows them
 * decides what a change does: the card applies it at once, the page keeps it until "Speichern".
 */
public final class TraderFields {
    private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");

    /** One field as it is to be shown. */
    public record Field(String name, Region control, String explanation) {
    }

    private final MultiChoiceMenu<TraderProfile.Market> markets = new MultiChoiceMenu<>("Wo nach Werten gesucht wird", "Alle Märkte");
    private final CompactComboBox<TraderProfile.Horizon> horizon = new CompactComboBox<>(TraderProfile.Horizon::label);
    private final MultiChoiceMenu<TraderProfile.Product> products = new MultiChoiceMenu<>("Womit du handelst", "Alle Produkte");
    private final CompactComboBox<TraderProfile.Product> preferred = new CompactComboBox<>(TraderProfile.Product::label);
    private final TextField loss = new TextField();
    private final TextField stake = new TextField();
    private final CompactComboBox<TraderProfile.Experience> experience = new CompactComboBox<>(TraderProfile.Experience::label);
    private final CheckBox rising = new CheckBox();
    private final List<Field> all;
    private final Consumer<UnaryOperator<TraderProfile>> onChange;
    /** What the fields stand for; a field with something unusable in it returns to this when it is left. */
    private TraderProfile shown;
    private boolean showing;

    /**
     * @param profile  what the fields show at first
     * @param onChange called with every change the user makes, as a step to apply to the profile
     */
    public TraderFields(TraderProfile profile, Consumer<UnaryOperator<TraderProfile>> onChange) {
        this.onChange = Objects.requireNonNull(onChange, "onChange");
        for (TraderProfile.Market market : TraderProfile.Market.values()) markets.add(market, market.label());
        for (TraderProfile.Product product : TraderProfile.Product.values()) products.add(product, product.label());
        horizon.getItems().setAll(TraderProfile.Horizon.values());
        experience.getItems().setAll(TraderProfile.Experience.values());
        preferred.getItems().setAll(TraderProfile.Product.values());
        markets.setId("trader-markets");
        horizon.setId("trader-horizon");
        products.setId("trader-products");
        preferred.setId("trader-preferred");
        loss.setId("trader-loss");
        stake.setId("trader-stake");
        experience.setId("trader-experience");
        rising.setId("trader-rising");
        all = List.of(
                new Field("Märkte", markets, "Wo Ideen, Rücksetzer und Suchen zuerst nachsehen."),
                new Field("Haltedauer", horizon, "So lange hältst du eine Position gewöhnlich."),
                new Field("Produkte", products, "Was dir vorgeschlagen wird."),
                new Field("Bevorzugt", preferred, "Was du meistens kaufst. Damit beginnt jeder Vorschlag, die anderen Produkte "
                        + "stehen dahinter."),
                new Field("Höchster Verlust je Handel", euro(loss), "So viel darf ein Handel bis zum Stopp höchstens kosten, "
                        + "Gebühren eingerechnet. Daraus ergibt sich die vorgeschlagene Stückzahl."),
                new Field("Höchster Einsatz je Handel", euro(stake), "Mehr Geld steckt der Vorschlag nicht in einen einzelnen "
                        + "Handel, auch wenn der Stopp nah ist."),
                new Field("Nur auf steigende Kurse", rising, "Keine Vorschläge, die von fallenden Kursen leben, etwa "
                        + "Put-Optionsscheine."),
                new Field("Erfahrung", experience, "Wie ausführlich die Berater erklären und wo die Trading-Schule beginnt."));

        markets.setOnChosen(chosen -> change(value -> value.withMarkets(chosen)));
        products.setOnChosen(chosen -> change(value -> value.withProducts(chosen)));
        horizon.valueProperty().addListener((observable, before, chosen) -> {
            if (chosen != null) change(value -> value.withHorizon(chosen));
        });
        preferred.valueProperty().addListener((observable, before, chosen) -> {
            if (chosen != null) change(value -> value.withPreferred(chosen));
        });
        experience.valueProperty().addListener((observable, before, chosen) -> {
            if (chosen != null) change(value -> value.withExperience(chosen));
        });
        rising.selectedProperty().addListener((observable, before, on) -> change(value -> value.withRisingOnly(on)));
        amount(loss, (value, amount) -> value.withLossPerTrade(amount));
        amount(stake, (value, amount) -> value.withStakePerTrade(amount));
        for (Region control : List.of(markets, horizon, products, preferred, loss, stake, experience, rising)) control.getStyleClass().add("trader-field");
        Confidential.mark(loss, stake);
        show(profile);
    }

    /** All fields in the order they are shown. */
    public List<Field> all() {
        return all;
    }

    /** Shows a profile without calling that a change. A field the user is typing in keeps their text. */
    public void show(TraderProfile profile) {
        shown = Objects.requireNonNull(profile, "profile");
        showing = true;
        try {
            markets.setChosen(profile.markets());
            products.setChosen(profile.products());
            preferred.setValue(profile.preferred());
            horizon.setValue(profile.horizon());
            experience.setValue(profile.experience());
            rising.setSelected(profile.risingOnly());
            if (!loss.isFocused()) loss.setText(text(profile.lossPerTrade()));
            if (!stake.isFocused()) stake.setText(text(profile.stakePerTrade()));
        } finally {
            showing = false;
        }
    }

    private void change(UnaryOperator<TraderProfile> step) {
        if (showing) return;
        // One choice can bring another with it: what is preferred also belongs to what is bought.
        show(step.apply(shown));
        onChange.accept(step);
    }

    /** Takes over what is typed as soon as it is an amount; leaving the field puts the last valid one back. */
    private void amount(TextField field, BiFunction<TraderProfile, Money, TraderProfile> step) {
        field.textProperty().addListener((observable, before, text) -> {
            Optional<Money> amount = parse(text);
            field.pseudoClassStateChanged(INVALID, amount.isEmpty());
            amount.ifPresent(taken -> change(value -> step.apply(value, taken)));
        });
        field.focusedProperty().addListener((observable, before, focused) -> {
            if (!focused) show(shown);
        });
    }

    /** An amount as Germans write it: "2000", "2.000", "2.000,50" or "49,90"; empty for anything else. */
    static Optional<Money> parse(String text) {
        String cleaned = text == null ? "" : text.replace("€", "").replaceAll("[\\s\\u00a0]", "");
        if (cleaned.matches("\\d{1,3}(\\.\\d{3})+(,\\d{1,2})?")) cleaned = cleaned.replace(".", "");
        else if (!cleaned.matches("\\d{1,9}([.,]\\d{1,2})?")) return Optional.empty();
        BigDecimal amount = new BigDecimal(cleaned.replace(',', '.'));
        return amount.signum() > 0 ? Optional.of(new Money(amount, TraderProfile.CURRENCY)) : Optional.empty();
    }

    /** The same way round: "2.000" for whole euros, "49,90" with cents. */
    static String text(Money money) {
        boolean whole = money.amount().stripTrailingZeros().scale() <= 0;
        return String.format(Locale.GERMANY, whole ? "%,.0f" : "%,.2f", money.amount());
    }

    private static HBox euro(TextField field) {
        field.setPrefColumnCount(6);
        field.setAlignment(Pos.CENTER_RIGHT);
        field.setMinHeight(Ui.CONTROL_HEIGHT);
        field.setPrefHeight(Ui.CONTROL_HEIGHT);
        field.setMaxHeight(Ui.CONTROL_HEIGHT);
        HBox box = new HBox(5, field, new Label("€"));
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }
}
