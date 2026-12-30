package demo.ui.fx.research.journal;

import com.aresstack.aitrader.domain.journal.JournalText;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Small parts and texts the journal's views share. */
final class JournalUi {
    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY).withZone(ZONE);
    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("dd.MM.yyyy, H:mm 'Uhr'", Locale.GERMANY).withZone(ZONE);

    private JournalUi() {
    }

    static Label label(String text, String... styles) {
        Label label = new Label(text);
        label.getStyleClass().addAll(styles);
        label.setWrapText(true);
        label.setMinWidth(0);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    static Hyperlink link(String text, Runnable run) {
        Hyperlink link = new Hyperlink(text);
        link.getStyleClass().add("quiet-link");
        link.setOnAction(event -> {
            link.setVisited(false);
            run.run();
        });
        return link;
    }

    static <N extends Node> N tip(N node, String text) {
        Tooltip tip = text == null || text.isBlank() ? null : new Tooltip(text);
        if (tip != null) {
            tip.setWrapText(true);
            tip.setMaxWidth(380);
        }
        if (node instanceof Control control) control.setTooltip(tip);
        else if (tip != null) Tooltip.install(node, tip);
        return node;
    }

    static void show(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    /** Green for a gain, red for a loss, neither for nothing. */
    static void colour(Node node, Number amount) {
        node.getStyleClass().removeAll("price-up", "price-down");
        if (amount != null && Math.abs(amount.doubleValue()) >= 0.005) node.getStyleClass().add(amount.doubleValue() > 0 ? "price-up" : "price-down");
    }

    static String day(Instant time) {
        return time == null ? "–" : DAY.format(time);
    }

    static String moment(Instant time, boolean timed) {
        return timed ? MOMENT.format(time) : DAY.format(time);
    }

    static String price(BigDecimal price, String currency) {
        if (price == null) return "–";
        int places = price.abs().compareTo(BigDecimal.ONE) < 0 ? 3 : 2;
        String text = String.format(Locale.GERMANY, "%,." + places + "f", price.setScale(places, RoundingMode.HALF_UP));
        return text + " " + (currency.equals("EUR") ? "€" : currency);
    }

    static String pieces(BigDecimal quantity) {
        return quantity.setScale(Math.max(0, Math.min(3, quantity.stripTrailingZeros().scale())), RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    static String euros(Number amount) {
        return amount == null ? "–" : JournalText.signed(amount);
    }
}
