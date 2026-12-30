package demo.ui.fx.search;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.setup.access.AccessHint;
import demo.ui.fx.setup.access.BrokerAccess;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.InputEvent;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.util.Duration;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;

/**
 * Finds instruments for a text field: searches while the user types and lists the hits in a popup, the best one first
 * and selected, with a tab for each kind above them. The search in the title bar and the one in the windows both work
 * through this class; they only differ in where the popup stands and in what becomes of the chosen hit.
 *
 * <p>The keyboard stays in the field: up and down move through the hits, Enter takes the selected one, Escape ends the
 * search. Enter never takes a hit that was found for another text than the one in the field. Pressed before there are
 * hits it searches at once and takes the hit by itself when there is no doubt: the only one, or the one whose number
 * or name was typed, "846900" as well as "dax".
 */
public final class InstrumentFinder {
    /** Shows the popup at its place below the field. */
    @FunctionalInterface public interface Place {
        void show(Popup popup, Region content);
    }

    /** Takes a chosen hit; the keys held down meanwhile may ask for something else than usual. */
    @FunctionalInterface public interface Chosen {
        void accept(Instrument instrument, boolean shift, boolean alt);
    }

    private record Keys(boolean shift, boolean alt) {
        static Keys of(InputEvent event) {
            if (event instanceof KeyEvent key) return new Keys(key.isShiftDown(), key.isAltDown());
            return new Keys(false, false);
        }
    }

    /** A single letter says too little. */
    private static final int SHORTEST = 2;
    private static final int VISIBLE_HITS = 7;
    private static final double ROW = 38;
    /** A pause in typing starts the search. */
    private final PauseTransition typing = new PauseTransition(Duration.millis(350));
    /** A quick answer needs no word about the search; a slow one does. */
    private final PauseTransition waiting = new PauseTransition(Duration.millis(400));

    private final TextField field;
    private final MarketOverview overview;
    private final Executor worker;
    private final Place place;
    private final Chosen chosen;
    private final HitTabs tabs = new HitTabs(this::openTab);
    private final ListView<Instrument> hits = new ListView<>();
    private final Label status = new Label();
    /** Signed out there is nothing to find; the login is one click away, and the search goes on once it is done. */
    private final AccessHint signedOut = AccessHint.of(BrokerAccess.ID, "Gesucht wird bei comdirect.");
    private final StackPane login = new StackPane(signedOut);
    private final VBox content = new VBox(tabs, hits, status, login);
    private final Popup popup = new Popup();
    private Runnable cancelled = () -> { };
    /** The text the listed hits were found for, and the one being searched for; null when there is none. */
    private String listed, running;
    /** Set when Enter was pressed for the search that is running. */
    private Keys wanted;
    private long version;

    public InstrumentFinder(TextField field, MarketOverview overview, Executor worker, Place place, Chosen chosen) {
        this.field = field;
        this.overview = overview;
        this.worker = worker;
        this.place = place;
        this.chosen = chosen;
        configurePopup();
        typing.setOnFinished(event -> search(text(), null));
        waiting.setOnFinished(event -> {
            say("Suche läuft …", "");
            show();
        });
        field.textProperty().addListener((observable, before, text) -> {
            forget();
            if (text().length() < SHORTEST) hide();
            else typing.playFromStart();
        });
        field.focusedProperty().addListener((observable, before, focused) -> {
            if (!focused) hide();
        });
        field.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
    }

    /** Called when the user ends the search with Escape. */
    public void setOnCancelled(Runnable action) {
        cancelled = action;
    }

    /** Searches now, without waiting for a pause in typing, and takes the hit when there is no doubt. */
    public void search() {
        search(text(), new Keys(false, false));
    }

    /** Closes the list and gives up a running search. */
    public void hide() {
        typing.stop();
        forget();
        popup.hide();
        tabs.reset();
    }

    public boolean isShowing() {
        return popup.isShowing();
    }

    /** The hits of the open tab. */
    public List<Instrument> hits() {
        return List.copyOf(hits.getItems());
    }

    private String text() {
        return field.getText() == null ? "" : field.getText().strip();
    }

    /** Makes the answer to the running search obsolete. */
    private void forget() {
        version++;
        running = null;
        wanted = null;
        waiting.stop();
    }

    private void keyPressed(KeyEvent event) {
        switch (event.getCode()) {
            case ENTER -> {
                Instrument selected = hits.getSelectionModel().getSelectedItem();
                if (popup.isShowing() && selected != null && text().equals(listed)) choose(selected, Keys.of(event));
                else search(text(), Keys.of(event));
                event.consume();
            }
            case DOWN -> {
                if (popup.isShowing()) select(hits.getSelectionModel().getSelectedIndex() + 1);
                else search(text(), null);
                event.consume();
            }
            case UP -> {
                if (!popup.isShowing()) return;
                select(hits.getSelectionModel().getSelectedIndex() - 1);
                event.consume();
            }
            case ESCAPE -> {
                hide();
                field.clear();
                cancelled.run();
                event.consume();
            }
            default -> { }
        }
    }

    private void select(int index) {
        if (index < 0 || index >= hits.getItems().size()) return;
        hits.getSelectionModel().select(index);
        hits.scrollTo(Math.max(0, index - VISIBLE_HITS + 1));
    }

    /** @param keys set when the hit is to be taken if there is no doubt; null only lists the hits */
    private void search(String text, Keys keys) {
        typing.stop();
        if (text.length() < SHORTEST) return;
        if (keys != null) wanted = keys;
        // The answer to this text is on its way already.
        if (text.equals(running)) return;
        Keys asked = wanted;
        forget();
        wanted = asked;
        running = text;
        long request = version;
        if (!popup.isShowing()) list(null, List.of());
        waiting.playFromStart();
        worker.execute(() -> {
            try {
                InstrumentSearchResult result = overview.findInstruments(text);
                Instrument meant = SelectionDefaults.instrument(result.instruments(), text)
                        .filter(best -> result.instruments().size() == 1 || overview.means(text, best)).orElse(null);
                Platform.runLater(() -> { if (request == version) found(text, result, meant); });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (request == version) failed(failure); });
            }
        });
    }

    /** @param meant the hit nobody can doubt; null when the user has to decide */
    private void found(String text, InstrumentSearchResult result, Instrument meant) {
        Keys keys = wanted;
        forget();
        list(text, result.instruments());
        say(InstrumentText.hitNote(result), InstrumentText.missingHits(result));
        if (keys != null && hits.getItems().contains(meant)) choose(meant, keys);
        else show();
    }

    private void failed(RuntimeException failure) {
        forget();
        list(null, List.of());
        boolean lacking = signedOut.isVisible();
        say(lacking ? "" : InstrumentText.failure(failure), "");
        login.setVisible(lacking);
        show();
    }

    private void choose(Instrument instrument, Keys keys) {
        hide();
        field.clear();
        chosen.accept(instrument, keys.shift(), keys.alt());
    }

    private void list(String text, List<Instrument> instruments) {
        listed = text;
        tabs.sort(instruments);
        openTab();
    }

    private void openTab() {
        List<Instrument> shown = tabs.shown();
        hits.getItems().setAll(shown);
        hits.scrollTo(0);
        hits.setPrefHeight(Math.min(shown.size(), VISIBLE_HITS) * ROW + 2);
        hits.setVisible(!shown.isEmpty());
        hits.setManaged(!shown.isEmpty());
        SelectionDefaults.instrument(shown, listed).ifPresent(hits.getSelectionModel()::select);
    }

    /** The line below the hits, there only when it has something to say. */
    private void say(String text, String explanation) {
        login.setVisible(false);
        status.setText(text);
        status.setTooltip(explanation.isEmpty() ? null : new Tooltip(explanation));
        status.setVisible(!text.isEmpty());
        status.setManaged(!text.isEmpty());
    }

    private void show() {
        if (field.getScene() == null || field.getScene().getWindow() == null) return;
        if (!popup.isShowing()) place.show(popup, content);
    }

    private void configurePopup() {
        hits.setFixedCellSize(ROW);
        // While the popup is open every key goes to it first; without the focus it leaves them to the field.
        hits.setFocusTraversable(false);
        hits.setCellFactory(ignored -> new Hit());
        hits.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            Instrument selected = hits.getSelectionModel().getSelectedItem();
            if (event.getButton() == MouseButton.PRIMARY && event.isStillSincePress() && selected != null) choose(selected, Keys.of(event));
        });
        // A hit can also be dragged into a particular window.
        InstrumentDrag.source(hits, () -> Optional.ofNullable(hits.getSelectionModel().getSelectedItem()).map(InstrumentTransfer::of));
        status.getStyleClass().add("caption");
        login.managedProperty().bind(login.visibleProperty());
        login.setVisible(false);
        signedOut.then(() -> {
            if (login.isVisible()) search(text(), null);
        });
        content.getStyleClass().add("search-popup");
        popup.getContent().add(content);
        popup.setAutoHide(true);
        popup.setAutoFix(true);
        popup.setHideOnEscape(false);
        // The press that closes the hits also reaches what was pressed.
        popup.setConsumeAutoHidingEvents(false);
    }

    /** One hit: the name people know it by, below it what tells it from the others. */
    private final class Hit extends ListCell<Instrument> {
        private final Label name = new Label();
        private final Label details = new Label();
        private final VBox lines = new VBox(name, details);

        Hit() {
            getStyleClass().add("search-hit");
            details.getStyleClass().add("search-hit-details");
            lines.setAlignment(Pos.CENTER_LEFT);
            // As wide as the list: a long name ends in dots, nothing scrolls sideways.
            setPrefWidth(0);
        }

        @Override protected void updateItem(Instrument instrument, boolean empty) {
            super.updateItem(instrument, empty);
            if (empty || instrument == null) {
                setGraphic(null);
                setTooltip(null);
                return;
            }
            name.setText(overview.commonName(instrument));
            details.setText(InstrumentText.hit(instrument, name.getText()));
            setTooltip(new Tooltip(InstrumentText.details(instrument)));
            setGraphic(lines);
        }
    }
}
