package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.many.ManyValues;
import com.aresstack.aitrader.application.watchlist.many.ManyValues.Standing;
import com.aresstack.aitrader.application.watchlist.many.ManyValues.State;
import com.aresstack.aitrader.application.watchlist.many.ManyValues.Value;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.search.InstrumentFinder;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.StyleSwitch;
import demo.ui.fx.workspace.DesktopContext;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.util.Locale;
import java.util.stream.Stream;

/**
 * One pasted value: whether it joins, the security that was found, and what stood there. A click on the name offers the other hits
 * and a search; where nothing was found the search stands there already, with the text in it.
 */
final class PastedLine extends HBox {
    private static final double TICK = 20, NUMBER = 96, WRITTEN = 176;

    private final DesktopContext context;
    private final ManyValues values;
    private final Value value;
    private final CheckBox tick = new CheckBox();
    private final Node doubt = Icons.of(Icons.ALERT, 13);
    private final Button name = new Button();
    private final Label number = new Label();
    private final Label written = new Label();
    private final StackPane middle = new StackPane(name);
    /** The search in this line, once somebody needs it. */
    private TextField field;
    private InstrumentFinder finder;
    /** The user looks for something else than what was found. */
    private boolean looking;
    /** What the name says at the moment, so that nothing is made anew for the same. */
    private Instrument shown;

    PastedLine(DesktopContext context, ManyValues values, Value value) {
        this.context = context;
        this.values = values;
        this.value = value;
        getStyleClass().add("pasted-line");
        setAlignment(Pos.CENTER_LEFT);
        tick.setOnAction(event -> values.want(value, tick.isSelected()));
        StackPane box = new StackPane(tick);
        fixed(box, TICK);
        name.getStyleClass().add("pasted-name");
        name.setAlignment(Pos.CENTER_LEFT);
        name.setMaxWidth(Double.MAX_VALUE);
        name.setMinWidth(0);
        name.setWrapText(true);
        name.setMnemonicParsing(false);
        name.setOnAction(event -> {
            Bounds at = name.localToScreen(name.getLayoutBounds());
            // Below the name, but not of its kind: a menu takes the letters of whatever opens it.
            hits().show(this, at.getMinX(), at.getMaxY());
        });
        middle.setAlignment(Pos.CENTER_LEFT);
        middle.setMinWidth(0);
        HBox.setHgrow(middle, Priority.ALWAYS);
        number.getStyleClass().add("pasted-number");
        fixed(number, NUMBER);
        written.getStyleClass().add("pasted-text");
        fixed(written, WRITTEN);
        getChildren().addAll(box, middle, number, written);
        show();
    }

    private static void fixed(Region region, double width) {
        region.setMinWidth(width);
        region.setPrefWidth(width);
        region.setMaxWidth(width);
    }

    Value value() {
        return value;
    }

    /** What is known about the value now. */
    void show() {
        boolean open = value.state() == State.UNKNOWN || looking;
        tick.setVisible(value.possible() && !looking);
        tick.setSelected(value.joins());
        search(open);
        Instrument found = value.chosen().orElse(null);
        if (found != shown || name.getText().isEmpty()) {
            shown = found;
            name.setText(found == null ? value.written().text() : context.overview().commonName(found));
            name.setTooltip(found == null ? null : new Tooltip(InstrumentText.details(found)));
            tick.setAccessibleText(name.getText());
        }
        name.setDisable(found == null);
        boolean doubtful = value.state() == State.DOUBTFUL && value.joins();
        name.setGraphic(doubtful ? doubt : null);
        number.setText(found == null || open ? "" : number(found));
        String said = said();
        written.setText(said != null ? said : doubtful || differs(found) ? "„" + value.written().text() + "“" : "");
        written.setTooltip(tip(said, doubtful));
        StyleSwitch.choose(this, !value.joins() && !open ? "stays-out" : null, "stays-out");
        StyleSwitch.choose(written, value.state() == State.UNKNOWN || value.state() == State.FAILED || value.state() == State.UNTRADED ? "missing" : null, "missing");
    }

    /** Whether what was written names neither what the security is called nor its number, so that somebody would want to compare. */
    private boolean differs(Instrument found) {
        String text = value.written().text().toLowerCase(Locale.ROOT);
        return Stream.of(name.getText(), found.wkn(), found.isin()).noneMatch(known -> !known.isBlank() && text.contains(known.toLowerCase(Locale.ROOT)));
    }

    private static String number(Instrument instrument) {
        return !instrument.wkn().isBlank() ? instrument.wkn() : !instrument.isin().isBlank() ? instrument.isin() : instrument.symbol();
    }

    /** Why it does not join or is not there yet; null where only what was written is to be said. */
    private String said() {
        if (looking) return "";
        if (value.standing() == Standing.ON_THE_LIST) return "steht schon drauf";
        if (value.standing() == Standing.FURTHER_UP) return "steht schon oben";
        return switch (value.state()) {
            case SEARCHING -> "wird gesucht …";
            case UNKNOWN -> "nicht gefunden";
            case UNTRADED -> "kein Handelsplatz";
            case FAILED -> "nicht gesucht";
            case FOUND, DOUBTFUL -> null;
        };
    }

    private Tooltip tip(String said, boolean doubtful) {
        String text = "„" + value.written().text() + "“";
        String why = value.trouble().map(InstrumentText::failure).orElse(doubtful ? "Dazu passen mehrere. Ein Klick auf den Namen zeigt die anderen." : "");
        if (said == null && why.isEmpty() && text.length() < 20) return null;
        Tooltip tip = new Tooltip(why.isEmpty() ? text : text + "\n" + why);
        tip.setWrapText(true);
        tip.setMaxWidth(420);
        return tip;
    }

    // ── Another security than the one that was found ───────────

    private ContextMenu hits() {
        ContextMenu menu = new ContextMenu();
        for (Instrument hit : value.hits()) {
            String called = context.overview().commonName(hit), details = InstrumentText.hit(hit, called);
            RadioMenuItem item = new RadioMenuItem(details.isEmpty() ? called : called + "  ·  " + details);
            item.setMnemonicParsing(false);
            item.setSelected(hit.equals(value.chosen().orElse(null)));
            item.setOnAction(event -> values.choose(value, hit));
            menu.getItems().add(item);
        }
        MenuItem other = new MenuItem("Anderen Wert suchen …");
        other.setOnAction(event -> {
            looking = true;
            show();
            field.requestFocus();
            field.selectAll();
        });
        menu.getItems().addAll(new SeparatorMenuItem(), other);
        return menu;
    }

    private void search(boolean open) {
        if (open && field == null) {
            field = new TextField(value.written().text());
            field.setPromptText("Name, WKN oder ISIN");
            field.setAccessibleText("Wert suchen");
            field.setTooltip(new Tooltip("Anderer Name, WKN oder ISIN für „" + value.written().text() + "“"));
            field.focusedProperty().addListener((observable, before, focused) -> {
                if (focused) lookUp();
            });
            middle.getChildren().add(field);
        }
        if (field != null) field.setVisible(open);
        name.setVisible(!open);
    }

    /** The hits need a window of their own, so a line only gets them when its field is used. */
    private void lookUp() {
        if (finder != null) return;
        finder = new InstrumentFinder(field, context.overview(), context.worker(), InstrumentFinder.Place.at(field), (found, shift, alt) -> {
            looking = false;
            rest();
            values.choose(value, found);
        });
        finder.setOnCancelled(() -> {
            looking = false;
            rest();
            show();
            getParent().requestFocus();
        });
    }

    /** Ready for the next time, with the text it came with and without a search for it. */
    private void rest() {
        field.setText(value.written().text());
        finder.hide();
    }
}
