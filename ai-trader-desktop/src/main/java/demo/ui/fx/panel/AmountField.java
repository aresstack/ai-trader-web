package demo.ui.fx.panel;

import com.aresstack.aitrader.application.exchanges.QuoteText;
import javafx.animation.PauseTransition;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * A field for a number as people here write it: "2.000", "2000" or "3,85". The number counts while it is typed, after a
 * short breath. What cannot be read is marked and changes nothing; leaving the field brings back the number that counts.
 */
final class AmountField extends TextField {
    private static final PseudoClass WRONG = PseudoClass.getPseudoClass("wrong");
    private static final Pattern GROUPED = Pattern.compile("\\d{1,3}(\\.\\d{3})+(,\\d+)?"), PLAIN = Pattern.compile("\\d+(,\\d+)?"),
            POINT = Pattern.compile("\\d+\\.\\d{1,2}");

    private final PauseTransition breath = new PauseTransition(Duration.millis(350));
    private Consumer<BigDecimal> onNumber = number -> { };
    private BigDecimal counts;
    private boolean writing;

    AmountField(String purpose, double width) {
        getStyleClass().add("amount-field");
        setAlignment(Pos.CENTER_RIGHT);
        setTooltip(new Tooltip(purpose));
        setPrefWidth(width);
        setMinWidth(width);
        setMaxWidth(width);
        textProperty().addListener((observable, before, text) -> {
            if (writing) return;
            pseudoClassStateChanged(WRONG, number(text).isEmpty());
            breath.playFromStart();
        });
        breath.setOnFinished(event -> take());
        setOnAction(event -> take());
        focusedProperty().addListener((observable, before, focused) -> {
            if (focused) return;
            take();
            write();
        });
    }

    /** Called with every new number the user has typed. */
    void setOnNumber(Consumer<BigDecimal> handler) {
        onNumber = handler;
    }

    /** Shows the number that counts; a field the user is typing in is left alone. */
    void show(BigDecimal number) {
        counts = number;
        if (!isFocused() || breath.getStatus() != javafx.animation.Animation.Status.RUNNING && number(getText()).map(typed -> typed.compareTo(number) != 0).orElse(true)) write();
    }

    /** The number a text stands for; empty when it is none, or not more than zero. */
    static Optional<BigDecimal> number(String text) {
        String plain = text == null ? "" : text.replaceAll("[\\s\\u00a0\\u202f€]|(?i)stück|stk\\.?|eur", "");
        String digits = GROUPED.matcher(plain).matches() ? plain.replace(".", "").replace(',', '.') : PLAIN.matcher(plain).matches() ? plain.replace(',', '.')
                : POINT.matcher(plain).matches() ? plain : "";
        return digits.isEmpty() ? Optional.empty() : Optional.of(new BigDecimal(digits)).filter(value -> value.signum() > 0);
    }

    private void take() {
        breath.stop();
        number(getText()).filter(typed -> counts == null || typed.compareTo(counts) != 0).ifPresent(typed -> {
            counts = typed;
            onNumber.accept(typed);
        });
    }

    private void write() {
        breath.stop();
        writing = true;
        setText(counts == null ? "" : QuoteText.pieces(counts));
        writing = false;
        pseudoClassStateChanged(WRONG, false);
    }
}
