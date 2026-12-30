package demo.ui.fx.research.trader;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.MultiChoiceMenu;
import demo.ui.fx.ui.ToggleSwitch;
import demo.ui.fx.ui.Ui;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * "Mein Handel" on one small card: what the user trades, how long, and how much one trade may cost. Every
 * change applies at once, in every window that suggests, sizes or explains a trade; there is nothing to save.
 *
 * <p>Any window can offer it: {@link #menuItem} for its menu, {@link #open} beside a field that shows a value
 * from here, or the pane itself as part of a page.
 */
public final class TraderProfilePane extends VBox implements AutoCloseable {
    private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");

    private final TraderProfiles profiles;
    private final GridPane form = new GridPane();
    private final MultiChoiceMenu<TraderProfile.Market> markets = new MultiChoiceMenu<>("Wo nach Werten gesucht wird", "Alle Märkte");
    private final CompactComboBox<TraderProfile.Horizon> horizon = new CompactComboBox<>(TraderProfile.Horizon::label);
    private final MultiChoiceMenu<TraderProfile.Product> products = new MultiChoiceMenu<>("Womit du handelst", "Alle Produkte");
    private final CompactComboBox<TraderProfile.Product> preferred = new CompactComboBox<>(TraderProfile.Product::label);
    private final TextField loss = new TextField();
    private final TextField stake = new TextField();
    private final CompactComboBox<TraderProfile.Experience> experience = new CompactComboBox<>(TraderProfile.Experience::label);
    private final ToggleSwitch rising = new ToggleSwitch("", null);
    private final Subscription following;
    private boolean showing;

    public TraderProfilePane(TraderProfiles profiles) {
        super(8);
        this.profiles = profiles;
        getStyleClass().add("trader-profile");
        Label title = new Label("Mein Handel");
        title.getStyleClass().add("heading");
        form.setHgap(12);
        form.setVgap(6);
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

        row("Märkte", markets, "Wo Ideen, Rücksetzer und Suchen zuerst nachsehen.");
        row("Haltedauer", horizon, "So lange hältst du eine Position gewöhnlich.");
        row("Produkte", products, "Was dir vorgeschlagen wird.");
        row("Bevorzugt", preferred, "Was du meistens kaufst. Damit beginnt jeder Vorschlag, die anderen Produkte stehen dahinter.");
        row("Höchster Verlust je Handel", euro(loss), "So viel darf ein Handel bis zum Stopp höchstens kosten, Gebühren "
                + "eingerechnet. Daraus ergibt sich die vorgeschlagene Stückzahl.");
        row("Höchster Einsatz je Handel", euro(stake), "Mehr Geld steckt der Vorschlag nicht in einen einzelnen Handel, auch "
                + "wenn der Stopp nah ist.");
        row("Nur auf steigende Kurse", rising, "Keine Vorschläge, die von fallenden Kursen leben, etwa Put-Optionsscheine.");
        row("Erfahrung", experience, "Wie ausführlich die Berater erklären und wo die Trading-Schule beginnt.");
        getChildren().addAll(title, form);

        markets.setOnChosen(chosen -> profiles.change(profile -> profile.withMarkets(chosen)));
        products.setOnChosen(chosen -> profiles.change(profile -> profile.withProducts(chosen)));
        horizon.valueProperty().addListener((observable, before, chosen) -> {
            if (!showing && chosen != null) profiles.change(profile -> profile.withHorizon(chosen));
        });
        preferred.valueProperty().addListener((observable, before, chosen) -> {
            if (!showing && chosen != null) profiles.change(profile -> profile.withPreferred(chosen));
        });
        experience.valueProperty().addListener((observable, before, chosen) -> {
            if (!showing && chosen != null) profiles.change(profile -> profile.withExperience(chosen));
        });
        rising.selectedProperty().addListener((observable, before, on) -> {
            if (!showing) profiles.change(profile -> profile.withRisingOnly(on));
        });
        amount(loss, value -> profiles.change(profile -> profile.withLossPerTrade(value)));
        amount(stake, value -> profiles.change(profile -> profile.withStakePerTrade(value)));

        show(profiles.current());
        following = profiles.onChange(profile -> {
            if (Platform.isFxApplicationThread()) show(profile);
            else Platform.runLater(() -> show(profiles.current()));
        });
    }

    /** The entry for a window's menu; opens the card below the anchor, usually the menu button. */
    public static MenuItem menuItem(ResearchServices services, Node anchor) {
        MenuItem item = new MenuItem("Mein Handel …");
        item.setId("trader-profile-open");
        item.setDisable(services.find(TraderProfiles.class).isEmpty());
        item.setOnAction(event -> services.find(TraderProfiles.class).ifPresent(profiles -> open(anchor, profiles)));
        return item;
    }

    /** Shows the card below a control until the user clicks elsewhere or presses Escape. */
    public static Popup open(Node anchor, TraderProfiles profiles) {
        TraderProfilePane pane = new TraderProfilePane(profiles);
        pane.getStyleClass().add("search-popup");
        Popup popup = new Popup();
        popup.setAutoHide(true);
        popup.setHideOnEscape(true);
        popup.getContent().add(pane);
        popup.setOnHidden(event -> pane.close());
        var bounds = anchor.localToScreen(anchor.getBoundsInLocal());
        if (bounds != null) popup.show(anchor, bounds.getMinX(), bounds.getMaxY() + 2);
        return popup;
    }

    @Override public void close() {
        following.close();
    }

    private void show(TraderProfile profile) {
        showing = true;
        try {
            markets.setChosen(profile.markets());
            products.setChosen(profile.products());
            preferred.setValue(profile.preferred());
            horizon.setValue(profile.horizon());
            experience.setValue(profile.experience());
            rising.setSelected(profile.risingOnly());
            // A field the user is typing in keeps their text.
            if (!loss.isFocused()) loss.setText(text(profile.lossPerTrade()));
            if (!stake.isFocused()) stake.setText(text(profile.stakePerTrade()));
        } finally {
            showing = false;
        }
    }

    /** Takes over what is typed as soon as it is an amount; leaving the field puts the last valid one back. */
    private void amount(TextField field, Consumer<Money> taken) {
        field.textProperty().addListener((observable, before, text) -> {
            Optional<Money> value = parse(text);
            field.pseudoClassStateChanged(INVALID, value.isEmpty());
            if (!showing) value.ifPresent(taken);
        });
        field.focusedProperty().addListener((observable, before, focused) -> {
            if (!focused) show(profiles.current());
        });
        field.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) form.requestFocus();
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

    private void row(String name, Region control, String explanation) {
        int row = form.getRowCount();
        Label label = new Label(name);
        label.getStyleClass().add("muted");
        label.setMinWidth(Region.USE_PREF_SIZE);
        label.setLabelFor(control);
        label.setTooltip(new Tooltip(explanation));
        form.add(label, 0, row);
        form.add(control, 1, row);
        if (control instanceof MenuButton || control instanceof ComboBoxBase) control.setMaxWidth(Double.MAX_VALUE);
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
