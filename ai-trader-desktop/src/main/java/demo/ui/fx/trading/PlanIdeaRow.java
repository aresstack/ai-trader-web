package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.plan.PlanBasis;
import com.aresstack.aitrader.application.trading.plan.PlanEditor;
import com.aresstack.aitrader.application.trading.plan.PlanIdea;
import com.aresstack.aitrader.application.trading.plan.PlanIdeas;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Popup;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Why the price should rise, in one sentence, and how long that may take. Clicking into the empty field offers what
 * is known about the security already: reports, a setback, a buy signal, the course itself.
 */
final class PlanIdeaRow extends HBox {
    private static final double LINE = 26;
    private static final DateTimeFormatter UNTIL = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);

    private final TextField sentence = new TextField();
    private final PlanPriceField.MenuPart more;
    private final ChoiceMenu<Integer> time = new ChoiceMenu<>("Wie lange du höchstens halten willst");
    private final List<Integer> times = new ArrayList<>();
    private final Popup popup = new Popup();
    private final ListView<Line> list = new ListView<>();
    private Consumer<String> onTyped = text -> { };
    private Consumer<PlanIdea> onTaken = idea -> { };
    private List<PlanIdea> ideas = List.of();
    private boolean searching;
    private PlanBasis basis;
    private boolean filling;

    /** A heading, an idea under it, or the word that more is on its way. */
    private record Line(String heading, PlanIdea idea) {
    }

    PlanIdeaRow() {
        super(8);
        setAlignment(Pos.CENTER_LEFT);
        sentence.setId("plan-idea");
        sentence.setAccessibleText("Idee");
        sentence.setMaxWidth(Double.MAX_VALUE);
        sentence.setMinWidth(120);
        sentence.textProperty().addListener((observable, before, text) -> {
            if (filling) return;
            popup.hide();
            onTyped.accept(text);
        });
        sentence.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            if (sentence.getText().isBlank() && sentence.isEditable()) open();
        });
        sentence.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.DOWN) {
                if (popup.isShowing()) list.requestFocus();
                else open();
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE && popup.isShowing()) {
                popup.hide();
                event.consume();
            }
        });
        more = new PlanPriceField.MenuPart("plan-idea-menu", "Vorschläge für die Idee", () -> {
            if (popup.isShowing()) popup.hide();
            else open();
        });
        HBox field = new HBox(sentence, more);
        field.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(sentence, Priority.ALWAYS);
        HBox.setHgrow(field, Priority.ALWAYS);

        time.setId("plan-time");
        time.setAccessibleText("Haltedauer");
        for (TraderProfile.Horizon horizon : TraderProfile.Horizon.values()) time(horizon.tradingDays(), horizon.label());
        getChildren().addAll(field, time);

        list.setId("plan-ideas");
        list.getStyleClass().add("plan-ideas");
        list.setFixedCellSize(LINE);
        list.setCellFactory(view -> new Cell());
        list.setPlaceholder(new Label());
        list.setOnMouseClicked(event -> pick());
        list.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) pick();
            else if (event.getCode() == KeyCode.ESCAPE) popup.hide();
        });
        popup.setAutoHide(true);
        popup.setHideOnEscape(true);
        popup.getContent().add(list);
    }

    private void time(int days, String label) {
        times.add(days);
        time.add(days, label);
    }

    void setOnTyped(Consumer<String> handler) {
        onTyped = handler;
    }

    void setOnTaken(Consumer<PlanIdea> handler) {
        onTaken = handler;
    }

    void setOnTime(Consumer<Integer> handler) {
        time.setOnChosen(handler);
    }

    void show(PlanEditor editor) {
        basis = editor.basis();
        filling = true;
        try {
            if (!sentence.getText().equals(editor.idea())) sentence.setText(editor.idea());
        } finally {
            filling = false;
        }
        String share = ProductText.underlying(basis.share());
        sentence.setPromptText("Warum soll " + share + " steigen?");
        sentence.setTooltip(PlanPriceField.tip(editor.idea().isBlank() ? "Ein Satz genügt. Er hilft dir später zu prüfen, ob die Idee noch stimmt."
                : editor.idea() + (editor.source().isBlank() ? "" : "\nQuelle: " + editor.source())));
        boolean usable = !editor.readOnly();
        sentence.setEditable(usable);
        more.setDisable(!usable);
        time.setDisable(!usable);
        int days = editor.holdingDays();
        if (!times.contains(days)) time(days, days + " Börsentage");
        time.setWanted(days);
        time.setTooltip(new Tooltip("Wie lange du höchstens halten willst: bis zum " + UNTIL.format(editor.until())));
    }

    /** @param further whether more ideas are on their way */
    void ideas(List<PlanIdea> known, boolean further) {
        ideas = List.copyOf(known);
        searching = further;
        if (popup.isShowing()) fill();
    }

    List<PlanIdea> ideas() {
        return ideas;
    }

    void focusSentence() {
        sentence.requestFocus();
        sentence.end();
    }

    void clear(String prompt) {
        filling = true;
        sentence.clear();
        filling = false;
        sentence.setPromptText(prompt);
        sentence.setEditable(false);
        more.setDisable(true);
        popup.hide();
        ideas = List.of();
    }

    private void open() {
        if (getScene() == null || getScene().getWindow() == null || ideas.isEmpty() && !searching) return;
        fill();
        list.getStylesheets().setAll(getScene().getStylesheets());
        Bounds place = sentence.localToScreen(sentence.getBoundsInLocal());
        if (place == null) return;
        popup.show(sentence, place.getMinX(), place.getMaxY() + 2);
    }

    private void fill() {
        List<Line> lines = new ArrayList<>();
        PlanIdea.Kind last = null;
        for (PlanIdea idea : ideas.stream().sorted(Comparator.comparing(PlanIdea::kind)).toList()) {
            if (idea.kind() != last) lines.add(new Line(heading(idea.kind()), null));
            last = idea.kind();
            lines.add(new Line(null, idea));
        }
        if (searching) lines.add(new Line("Weitere werden gesucht …", null));
        list.getItems().setAll(lines);
        list.setPrefWidth(Math.max(420, sentence.getWidth() + more.getWidth()));
        list.setPrefHeight(Math.min(12, Math.max(1, lines.size())) * LINE + 4);
    }

    private static String heading(PlanIdea.Kind kind) {
        return switch (kind) {
            case TRADE_IDEA -> "Handelsideen";
            case PULLBACK -> "Rücksetzer";
            case STRATEGY -> "Kaufsignale";
            case COURSE -> "Aus dem Kursverlauf";
            case NEWS -> "Aus den Nachrichten";
        };
    }

    private void pick() {
        Line line = list.getSelectionModel().getSelectedItem();
        if (line == null || line.idea() == null) return;
        popup.hide();
        onTaken.accept(line.idea());
        sentence.requestFocus();
        sentence.end();
    }

    private final class Cell extends ListCell<Line> {
        private final Label text = new Label();
        private final Label origin = new Label();
        private final HBox row = new HBox(12, text, origin);

        Cell() {
            row.setAlignment(Pos.CENTER_LEFT);
            text.setMinWidth(0);
            text.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(text, Priority.ALWAYS);
            origin.getStyleClass().add("muted");
            origin.setMinWidth(Region.USE_PREF_SIZE);
            // A row is as wide as the list, so that long sentences are cut and not the origin.
            row.setPrefWidth(0);
        }

        @Override protected void updateItem(Line line, boolean empty) {
            super.updateItem(line, empty);
            getStyleClass().remove("plan-ideas-heading");
            setText(null);
            setGraphic(null);
            setTooltip(null);
            setDisable(false);
            if (empty || line == null) return;
            if (line.idea() == null) {
                getStyleClass().add("plan-ideas-heading");
                setText(line.heading());
                setDisable(true);
                return;
            }
            PlanIdea idea = line.idea();
            text.setText(idea.text());
            String when = basis == null ? "" : PlanIdeas.ago(idea.at(), basis);
            origin.setText(idea.kind() == PlanIdea.Kind.NEWS && !idea.source().isBlank() ? idea.source() + (when.isEmpty() ? "" : ", " + when) : when);
            setGraphic(row);
            Tooltip tip = PlanPriceField.tip(idea.text() + (idea.prices() != null ? "\nBringt Einstieg, Stopp und Ziel mit."
                    : idea.usual() != null ? "\nBringt Stopp, Ziel und Haltedauer mit, so wie es bei dieser Strategie hier üblich war." : ""));
            setTooltip(tip);
        }
    }

    TextField sentence() {
        return sentence;
    }

    ChoiceMenu<Integer> time() {
        return time;
    }
}
