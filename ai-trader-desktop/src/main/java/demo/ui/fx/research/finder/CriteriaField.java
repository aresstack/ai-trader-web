package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.OpinionText;
import com.aresstack.aitrader.domain.alerts.AlertText;
import demo.ui.fx.ui.Ui;
import javafx.animation.PauseTransition;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.util.Duration;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A number, a day or a word among the criteria. It counts as soon as the user is done with it: with Enter, by leaving
 * the field, or by writing no further for a moment. What cannot be read stays with the reason below the field and is
 * not looked for.
 */
final class CriteriaField extends TextField {
    private static final Duration DONE = Duration.millis(1200);
    private static final String REFUSED = "refused";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final Pattern WHOLE_DAY = Pattern.compile("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4}|\\d{2})");
    private static final Pattern CODE = Pattern.compile("[A-Z0-9]{6}|[A-Z]{2}[A-Z0-9]{9}\\d");

    private final UnaryOperator<String> reader;
    private final PauseTransition pause = new PauseTransition(DONE);
    private final Tooltip reason = new Tooltip();
    private Runnable changed = () -> { };
    private String value = "";

    /** @param reader what was typed as the provider takes it; throws an {@link IllegalArgumentException} with a sentence for the user */
    private CriteriaField(String name, String prompt, UnaryOperator<String> reader) {
        this.reader = reader;
        getStyleClass().add("criteria-field");
        setAccessibleText(name);
        setPromptText(prompt);
        setMinWidth(0);
        setMaxWidth(Double.MAX_VALUE);
        setMinHeight(Ui.CONTROL_HEIGHT);
        setPrefHeight(Ui.CONTROL_HEIGHT);
        setMaxHeight(Ui.CONTROL_HEIGHT);
        reason.setAutoHide(true);
        pause.setOnFinished(event -> take(false));
        textProperty().addListener((observable, before, text) -> {
            accepted();
            if (isFocused()) pause.playFromStart();
        });
        setOnAction(event -> take(true));
        focusedProperty().addListener((observable, before, focused) -> {
            if (!focused) take(true);
        });
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ESCAPE || getText().equals(value)) return;
            setText(value);
            event.consume();
        });
    }

    static CriteriaField number(String name, String prompt) {
        return new CriteriaField(name, prompt, typed -> AlertText.read(typed, name).toPlainString().replace('.', ','));
    }

    /** A day, also said as "3 Monate". */
    static CriteriaField day(String name, String prompt, Supplier<LocalDate> today) {
        return new CriteriaField(name, prompt, typed -> DAY.format(day(typed, today.get())));
    }

    static CriteriaField word(String name) {
        return new CriteriaField(name, "", typed -> typed);
    }

    /** The WKN or ISIN of a product. */
    static CriteriaField number(String name) {
        return new CriteriaField(name, "", typed -> {
            String code = typed.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
            if (!CODE.matcher(code).matches()) throw new IllegalArgumentException("Eine WKN hat 6 Zeichen, eine ISIN 12.");
            return code;
        });
    }

    private static LocalDate day(String typed, LocalDate today) {
        Matcher whole = WHOLE_DAY.matcher(typed);
        if (!whole.matches()) return today.plusDays(OpinionText.days(typed, today));
        int year = Integer.parseInt(whole.group(3));
        try {
            return LocalDate.of(year < 100 ? 2000 + year : year, Integer.parseInt(whole.group(2)), Integer.parseInt(whole.group(1)));
        } catch (DateTimeException impossible) {
            throw new IllegalArgumentException("Diesen Tag gibt es nicht.");
        }
    }

    /** Told whenever something else is to be looked for. */
    void setOnChanged(Runnable listener) {
        changed = listener;
    }

    /** What is looked for, as the provider takes it; empty for nothing. */
    String value() {
        return value;
    }

    /** Shows a value without telling anybody. */
    void show(String next) {
        value = next;
        setText(next);
        pause.stop();
        accepted();
    }

    /** @param done whether the user has finished; a pause may also be one in the middle of a word */
    private void take(boolean done) {
        pause.stop();
        String typed = getText() == null ? "" : getText().strip(), read;
        if (typed.equals(value)) return;
        try {
            read = typed.isEmpty() ? "" : reader.apply(typed);
        } catch (IllegalArgumentException unreadable) {
            if (done) refuse(unreadable.getMessage());
            return;
        }
        if (done && !read.equals(typed)) {
            setText(read);
            pause.stop();
        }
        if (read.equals(value)) return;
        value = read;
        changed.run();
    }

    private void refuse(String message) {
        if (!getStyleClass().contains(REFUSED)) getStyleClass().add(REFUSED);
        reason.setText(message);
        // What was looked for before is not what stands here now.
        if (!value.isEmpty()) {
            value = "";
            changed.run();
        }
        var at = getScene() == null || getScene().getWindow() == null ? null : localToScreen(0, getHeight() + 3);
        if (at != null) reason.show(this, at.getX(), at.getY());
    }

    private void accepted() {
        getStyleClass().remove(REFUSED);
        reason.hide();
    }
}
