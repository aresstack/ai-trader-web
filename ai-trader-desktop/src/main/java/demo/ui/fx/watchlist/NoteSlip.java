package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.Personal;
import com.aresstack.aitrader.application.watchlist.PersonalBook;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.watchlist.WishOffer;
import com.aresstack.aitrader.application.watchlist.WishPrice;
import com.aresstack.aitrader.application.watchlist.WishWay;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.conditions.Mark;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.ToggleIconButton;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.List;

/**
 * The slip on which the user writes down what he wants to remember about a value: a note, and the price he waits for, with an
 * alarm on it if he likes. Everything on it can be left empty. {@link WatchNotes} opens it at a row and keeps what was written.
 */
final class NoteSlip extends VBox {
    static final double WIDTH = 320;
    private static final double INSIDE = WIDTH - 24;
    private static final String PEN = "M4 20 L5 15.5 L16 4.5 L19.5 8 L8.5 19 Z M13.8 6.7 L17.3 10.2";

    /** What the user wants to happen with the slip. */
    interface Owner {
        void keep();

        void forget();

        /** Where the other notes about the value stand. */
        void others();
    }

    private final WatchRow row;
    private final PersonalBook book;
    /** The user wants an alarm; the bell shows it as long as there is a price it can ring for. */
    private boolean ring;
    /** He has tried to keep a price that cannot be read; before that nothing is said about it, he may still be typing. */
    private boolean told;
    /** What had been noted down before. */
    private final Personal before;
    /** The price as it stood in the field at the beginning; as long as it does, it is the wish of before. */
    private final String shown;

    private final Label price = new Label();
    private final TextArea note = new TextArea();
    private final TextField wish = new TextField();
    private final Label unit = new Label();
    private final Label way = new Label();
    private final ToggleIconButton bell = new ToggleIconButton(Icons.BELL, "");
    private final FlowPane offers = new FlowPane(4, 4);
    private final Label hint = new Label();
    private final Button save = new Button("Speichern");
    private final ChangeListener<Watched> known = (observable, was, value) -> refresh();

    NoteSlip(WatchRow row, PersonalBook book, Owner owner) {
        super(8);
        this.row = row;
        this.book = book;
        before = book.of(row.entry());
        ring = before.alarm();
        shown = before.wish() == null ? "" : AlertText.price(before.wish().price());
        getStyleClass().add("note-slip");
        setPrefWidth(WIDTH);
        setMinWidth(WIDTH);
        setMaxWidth(WIDTH);
        Confidential.mark(note, wish, way);
        getChildren().addAll(head(owner), note(owner), wish(owner), offers, hint, foot(owner));
        offers.setPrefWrapLength(INSIDE);
        hint.getStyleClass().add("caption");
        hint.setId("note-hint");
        hint.setWrapText(true);
        hint.setMinHeight(Region.USE_PREF_SIZE);
        offer();
        // Whatever part of the slip has the keyboard: Escape forgets, and Enter keeps where it means nothing else.
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ESCAPE) return;
            event.consume();
            owner.forget();
        });
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ENTER) return;
            event.consume();
            owner.keep();
        });
        row.valueProperty().addListener(known);
        refresh();
    }

    /** The picture of writing something down, wherever a watchlist shows it. */
    static Node pen() {
        Node pen = Icons.of(PEN, 12);
        pen.getStyleClass().add("pen");
        return pen;
    }

    /** A note in one line, for a row. */
    static String line(Personal own) {
        return own.note().replaceAll("\\s+", " ");
    }

    // ── What stands on it ──────────────────────────────────────

    private Node head(Owner owner) {
        Label name = new Label(row.entry().instrumentName());
        name.getStyleClass().add("slip-name");
        name.setWrapText(true);
        name.setMinHeight(Region.USE_PREF_SIZE);
        HBox.setHgrow(name, Priority.ALWAYS);
        name.setMaxWidth(Double.MAX_VALUE);
        price.getStyleClass().add("slip-price");
        price.setMinWidth(Region.USE_PREF_SIZE);
        IconButton away = new IconButton(Icons.CLOSE, "Verwerfen", "Esc");
        away.setOnAction(event -> owner.forget());
        HBox head = new HBox(8, name, price, away);
        head.setAlignment(Pos.TOP_LEFT);
        return head;
    }

    private Node note(Owner owner) {
        note.setId("note-text");
        note.setText(before.note());
        note.setPromptText("Notiz schreiben");
        note.setTooltip(tip("Was willst du dir zu diesem Wert merken? Enter speichert, Umschalt+Enter beginnt eine neue Zeile."));
        note.setAccessibleText("Notiz");
        note.setWrapText(true);
        note.setPrefRowCount(3);
        note.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            switch (event.getCode()) {
                case ENTER -> {
                    if (event.isShiftDown()) note.replaceSelection("\n");
                    else owner.keep();
                }
                // It leads on, as in every other field; nobody indents a note.
                case TAB -> {
                    if (event.isShiftDown()) save.requestFocus();
                    else wish.requestFocus();
                }
                default -> {
                    return;
                }
            }
            event.consume();
        });
        return note;
    }

    private Node wish(Owner owner) {
        Label name = new Label("Wunschkurs");
        name.setMinWidth(Region.USE_PREF_SIZE);
        name.setLabelFor(wish);
        wish.setId("note-wish");
        wish.setText(shown);
        wish.setTooltip(tip("Der Kurs, auf den du wartest. Die Watchlist sagt dir, wenn er nah dran oder erreicht ist."));
        wish.setAccessibleText("Wunschkurs");
        wish.setPrefColumnCount(7);
        // It gives way to what is said beside it, which is of no use when it is cut.
        wish.setMinWidth(68);
        wish.setAlignment(Pos.CENTER_RIGHT);
        wish.textProperty().addListener((observable, was, now) -> refresh());
        wish.setOnAction(event -> owner.keep());
        unit.getStyleClass().add("muted");
        unit.setMinWidth(Region.USE_PREF_SIZE);
        way.setId("note-way");
        way.getStyleClass().add("muted");
        way.setMinWidth(Region.USE_PREF_SIZE);
        way.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(way, Priority.ALWAYS);
        bell.setId("note-alarm");
        appear(bell, book.alarming());
        bell.setOnAction(event -> {
            boolean priced = wanted() != null;
            // Without a price there is nothing to be told about: the bell leads to where it is entered, and rings for it then.
            ring = !priced || bell.isSelected();
            if (!priced) wish.requestFocus();
            refresh();
        });
        HBox line = new HBox(6, name, wish, unit, way, bell);
        line.setAlignment(Pos.CENTER_LEFT);
        return line;
    }

    /** Prices worth waiting for, so that usually nothing has to be typed. */
    private void offer() {
        offers.getChildren().clear();
        for (WishOffer each : WishOffer.below(row.value())) {
            Button chip = new Button(each.label() + " " + AlertText.price(each.price()));
            chip.getStyleClass().add("slip-offer");
            chip.setFocusTraversable(false);
            chip.setMinWidth(Region.USE_PREF_SIZE);
            chip.setOnAction(event -> {
                wish.setText(AlertText.price(each.price()));
                wish.requestFocus();
                wish.end();
            });
            offers.getChildren().add(chip);
        }
        appear(offers, !offers.getChildren().isEmpty());
    }

    private Node foot(Owner owner) {
        int more = book.more(row.entry());
        Hyperlink others = new Hyperlink(more == 1 ? "Eine weitere Notiz" : more + " weitere Notizen");
        others.setTooltip(tip("Ältere Notizen und die der Berater stehen im Aktienüberblick"));
        others.setFocusTraversable(false);
        others.setOnAction(event -> owner.others());
        appear(others, more > 0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        save.setId("note-save");
        save.getStyleClass().add("primary");
        save.setTooltip(tip("Speichert Notiz und Wunschkurs. Ein Klick neben den Zettel tut dasselbe."));
        save.setMinWidth(84);
        save.setOnAction(event -> owner.keep());
        HBox foot = new HBox(8, others, gap, save);
        foot.setAlignment(Pos.CENTER_LEFT);
        return foot;
    }

    private static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(300);
        return tip;
    }

    private static void appear(Node node, boolean there) {
        node.setVisible(there);
        node.setManaged(there);
    }

    // ── What it says ───────────────────────────────────────────

    /** The price, how far it still is, and what would keep an alarm on it silent: all of it follows the market and the keyboard. */
    private void refresh() {
        Watched value = row.value();
        String currency = value.entry().listing().currency();
        BigDecimal last = value.last().orElse(null);
        price.setText(last == null ? "" : AlertText.price(last, currency));
        // The wish of before may be in the currency of another venue; what is typed now is in that of this row.
        unit.setText(AlertText.unit(untouched() && before.wish() != null ? before.wish().currency() : currency));
        WishPrice wanted = wanted();
        bell.setSelected(ring && wanted != null);
        WishWay left = wanted == null ? null : value.noted(new Personal("", wanted, bell.isSelected())).wish().orElse(null);
        way.setText(left == null ? "" : left.words());
        bell.getTooltip().setText(wanted == null ? "Alarm auf den Wunschkurs, sobald einer da steht"
                : bell.isSelected() ? "Alarm wieder ausschalten" : "Alarm, wenn " + wanted.text() + " erreicht sind");
        bell.setDisable(wanted != null && !wanted.in(currency));
        String problem = problem();
        told &= !problem.isEmpty();
        say(told ? problem : left == null || last == null || !bell.isSelected() || !wanted.in(currency) ? ""
                : Mark.already(last, wanted.price(), left.side().way()));
    }

    private void say(String text) {
        hint.setText(text);
        appear(hint, !text.isEmpty());
    }

    private boolean untouched() {
        return wish.getText().strip().equals(shown);
    }

    /** The price on the slip; null while there is none, or none that can be read. */
    private WishPrice wanted() {
        return problem().isEmpty() ? wish() : null;
    }

    /** Why the price cannot be read; empty when it can, or when there is none. */
    String problem() {
        try {
            wish();
            return "";
        } catch (IllegalArgumentException unreadable) {
            return unreadable.getMessage();
        }
    }

    // ── What the user has written ──────────────────────────────

    String note() {
        return note.getText() == null ? "" : note.getText().strip();
    }

    /**
     * The price the user waits for; null without one.
     *
     * @throws IllegalArgumentException with a message for the user when it cannot be read
     */
    WishPrice wish() {
        if (untouched()) return before.wish();
        if (wish.getText().isBlank()) return null;
        return book.wish(row.value(), AlertText.readPositive(wish.getText(), "Der Wunschkurs"));
    }

    boolean alarm() {
        return bell.isSelected();
    }

    Personal before() {
        return before;
    }

    // ── The keyboard ───────────────────────────────────────────

    /** @param price whether the user wants to enter the price, not the note */
    void focus(boolean price) {
        if (price) {
            wish.requestFocus();
            wish.selectAll();
        } else {
            note.requestFocus();
            note.end();
        }
    }

    /** The price cannot be read: that is where the user has to go on. */
    void back() {
        told = true;
        refresh();
        focus(true);
    }

    /** The slip has gone. */
    void closed() {
        row.valueProperty().removeListener(known);
    }
}
