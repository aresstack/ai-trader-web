package demo.ui.fx.search;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.search.ProgramEntry;
import com.aresstack.aitrader.application.search.ProgramSearch;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.setup.access.AccessHint;
import demo.ui.fx.setup.access.BrokerAccess;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.InputEvent;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.PopupWindow;
import javafx.stage.Screen;
import javafx.util.Duration;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Finds instruments for a text field: searches while the user types and lists the hits in a popup, the best one first
 * and selected, with a tab for each kind above them. The search in the title bar and the one in the windows both work
 * through this class; they only differ in where the popup stands and in what becomes of the chosen hit.
 *
 * <p>The keyboard stays in the field: up and down move through the hits, Enter takes the selected one, Escape ends the
 * search. Enter never takes a hit that was found for another text than the one in the field. Pressed before there are
 * hits it searches at once and takes the hit by itself when there is no doubt: the only one, or the one whose number
 * or name was typed, "846900" as well as "dax".
 *
 * <p>The search in the title bar {@linkplain #alsoFind also finds} the windows, commands and settings of the program.
 */
public final class InstrumentFinder {
    /** Shows the popup at its place below the field. */
    @FunctionalInterface public interface Place {
        /** The hits need this much room below the row; without it they open above. In a narrow row they are wider than it. */
        double HITS = 340, NARROWEST = 420, WIDEST = 520;

        void show(Popup popup, Region content);

        /** Right below a row or a field, or above it where the screen ends. */
        static Place at(Region row) {
            return (popup, content) -> {
                Bounds at = row.localToScreen(row.getLayoutBounds());
                if (at == null) return;
                Rectangle2D screen = Screen.getScreensForRectangle(at.getMinX(), at.getMinY(), 1, 1).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
                double below = screen.getMaxY() - at.getMaxY(), above = at.getMinY() - screen.getMinY();
                boolean upwards = below < HITS && above > below;
                content.setPrefWidth(Math.clamp(row.getWidth(), NARROWEST, WIDEST));
                popup.setAnchorLocation(upwards ? PopupWindow.AnchorLocation.CONTENT_BOTTOM_LEFT : PopupWindow.AnchorLocation.CONTENT_TOP_LEFT);
                popup.show(row, at.getMinX(), upwards ? at.getMinY() - 3 : at.getMaxY() + 3);
            };
        }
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
    private final ListView<HitRow> hits = new ListView<>();
    private final Label status = new Label();
    /** Signed out there is nothing to find; the login is one click away, and the search goes on once it is done. */
    private final AccessHint signedOut = AccessHint.of(BrokerAccess.ID, "Gesucht wird bei comdirect.");
    private final StackPane login = new StackPane(signedOut);
    private final VBox content = new VBox(tabs, hits, status, login);
    private final Popup popup = new Popup();
    private Runnable cancelled = () -> { };
    /** What the program itself offers, and what takes a chosen entry; null in a search for securities only. */
    private ProgramSearch program;
    private Consumer<ProgramEntry> opens;
    /** What can be done with a security; null where one is only to be chosen. */
    private ResearchServices actions;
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
        waiting.setOnFinished(event -> searching());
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

    /**
     * Lists what the program itself has to offer with the securities, and on a tab of its own.
     *
     * @param takes opens a chosen entry
     */
    public void alsoFind(ProgramSearch search, Consumer<ProgramEntry> takes) {
        program = search;
        opens = takes;
        tabs.addProgram();
    }

    /**
     * A right-click on a security among the hits offers what can be done with it anywhere in the program, e.g. an alarm,
     * without opening it first.
     */
    public void offerActions(ResearchServices services) {
        actions = services;
    }

    /** Called when the user ends the search with Escape or with an entry of the menu on a hit. */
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

    /** The securities among the hits of the open tab. */
    public List<Instrument> hits() {
        return HitRow.securities(hits.getItems());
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
                HitRow selected = hits.getSelectionModel().getSelectedItem();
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
                end();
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
                        .filter(best -> overview.means(text, best)).orElse(null);
                Platform.runLater(() -> { if (request == version) found(text, result, meant); });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (request == version) failed(text, failure); });
            }
        });
    }

    /**
     * The answer takes its time. What the program itself has under exactly this name can be chosen meanwhile; everything
     * else waits for the securities, because no row may move under the mouse. Nothing is selected yet: Enter still
     * means whatever will be found.
     */
    private void searching() {
        List<ProgramSearch.Hit> named = offered(running).stream().filter(ProgramSearch.Hit::exact).toList();
        if (!named.isEmpty()) {
            list(running, HitRow.join(List.of(), null, named));
            hits.getSelectionModel().clearSelection();
        }
        say("Suche läuft …", "");
        show();
    }

    /** @param meant the security nobody can doubt; null when the user has to decide */
    private void found(String text, InstrumentSearchResult result, Instrument meant) {
        List<ProgramSearch.Hit> offered = offered(text);
        List<Instrument> found = result.instruments();
        Keys keys = wanted;
        forget();
        list(text, HitRow.join(found, meant, offered));
        boolean programOnly = found.isEmpty() && result.unresolvedIds().isEmpty() && !offered.isEmpty();
        say(programOnly ? "Kein Wertpapier gefunden" : InstrumentText.hitNote(result), InstrumentText.missingHits(result));
        boolean only = found.size() == 1 && offered.stream().noneMatch(ProgramSearch.Hit::exact);
        if (meant != null || only) take(new HitRow.Security(only ? found.getFirst() : meant), keys);
        else take(found.isEmpty() ? named(offered) : null, keys);
    }

    private void failed(String text, RuntimeException failure) {
        List<ProgramSearch.Hit> offered = offered(text);
        Keys keys = wanted;
        forget();
        list(offered.isEmpty() ? null : text, HitRow.join(List.of(), null, offered));
        boolean lacking = signedOut.isVisible();
        say(lacking ? "" : InstrumentText.failure(failure), "");
        login.setVisible(lacking);
        take(named(offered), keys);
    }

    private List<ProgramSearch.Hit> offered(String text) {
        return program == null || text == null ? List.of() : program.find(text);
    }

    /** What the program calls exactly as it was typed; null when there is no such thing. */
    private static HitRow named(List<ProgramSearch.Hit> offered) {
        if (offered.isEmpty() || offered.getFirst().closeness() != ProgramSearch.Closeness.NAMED) return null;
        return new HitRow.Program(offered.getFirst().entry());
    }

    /**
     * Takes a hit at once when Enter was pressed for it already, otherwise shows the list.
     *
     * @param sure the hit nobody can doubt; null when the user has to decide
     */
    private void take(HitRow sure, Keys keys) {
        if (keys != null && sure != null && hits.getItems().contains(sure)) choose(sure, keys);
        else show();
    }

    private void choose(HitRow row, Keys keys) {
        hide();
        field.clear();
        switch (row) {
            case HitRow.Security security -> chosen.accept(security.instrument(), keys.shift(), keys.alt());
            case HitRow.Program offer -> opens.accept(offer.entry());
        }
    }

    private void menu(HitRow.Security hit, double screenX, double screenY) {
        MenuItem chart = new MenuItem("Chart öffnen");
        chart.setOnAction(event -> choose(hit, new Keys(false, false)));
        ContextMenu menu = new ContextMenu(chart);
        // What an entry opens belongs to the field: the hits are gone by then, and it would go with them.
        InstrumentActions.attach(actions, menu, () -> Optional.of(new InstrumentActions.Target(hit.instrument(), null, null, PanelKind.SEARCH, field)));
        menu.setOnAction(event -> end());
        menu.show(hits, screenX, screenY);
    }

    /** The user has what they were looking for, or no longer wants it. */
    private void end() {
        hide();
        field.clear();
        cancelled.run();
    }

    private void list(String text, List<HitRow> rows) {
        listed = text;
        tabs.sort(rows);
        openTab();
    }

    private void openTab() {
        List<HitRow> shown = tabs.shown();
        hits.getItems().setAll(shown);
        hits.scrollTo(0);
        hits.setPrefHeight(Math.min(shown.size(), VISIBLE_HITS) * ROW + 2);
        hits.setVisible(!shown.isEmpty());
        hits.setManaged(!shown.isEmpty());
        if (shown.isEmpty()) return;
        if (shown.getFirst() instanceof HitRow.Program) hits.getSelectionModel().select(0);
        else SelectionDefaults.instrument(hits(), listed).map(HitRow.Security::new).ifPresent(hits.getSelectionModel()::select);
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
        signedOut.getChildren().forEach(child -> child.setFocusTraversable(false));
        hits.setCellFactory(ignored -> new Hit());
        hits.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            HitRow selected = hits.getSelectionModel().getSelectedItem();
            if (event.getButton() == MouseButton.PRIMARY && event.isStillSincePress() && selected != null) choose(selected, Keys.of(event));
        });
        // A security can also be dragged into a particular window.
        InstrumentDrag.source(hits, () -> hits.getSelectionModel().getSelectedItem() instanceof HitRow.Security security
                ? Optional.of(InstrumentTransfer.of(security.instrument())) : Optional.empty());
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

    /**
     * One hit: the name people know it by, below it what tells it from the others. What the program offers says at
     * the right what it is.
     */
    private final class Hit extends ListCell<HitRow> {
        private final Label name = new Label();
        private final Label details = new Label();
        private final VBox lines = new VBox(name, details);
        private final Label kind = new Label();
        private HBox offer;

        Hit() {
            getStyleClass().add("search-hit");
            details.getStyleClass().add("search-hit-details");
            kind.getStyleClass().add("search-hit-kind");
            kind.setMinWidth(Region.USE_PREF_SIZE);
            lines.setAlignment(Pos.CENTER_LEFT);
            lines.setMinWidth(0);
            // As wide as the list: a long name ends in dots, nothing scrolls sideways.
            setPrefWidth(0);
            setOnContextMenuRequested(event -> {
                if (actions != null && getItem() instanceof HitRow.Security security) menu(security, event.getScreenX(), event.getScreenY());
                event.consume();
            });
        }

        @Override protected void updateItem(HitRow row, boolean empty) {
            super.updateItem(row, empty);
            switch (empty ? null : row) {
                case null -> {
                    setGraphic(null);
                    setTooltip(null);
                }
                case HitRow.Security security -> show(security.instrument());
                case HitRow.Program program -> show(program.entry());
            }
        }

        private void show(Instrument instrument) {
            name.setText(overview.commonName(instrument));
            details.setText(InstrumentText.hit(instrument, name.getText()));
            details.setManaged(true);
            setTooltip(new Tooltip(InstrumentText.details(instrument)));
            setGraphic(lines);
        }

        private void show(ProgramEntry entry) {
            if (offer == null) {
                offer = new HBox(8, lines, kind);
                offer.setAlignment(Pos.CENTER_LEFT);
                HBox.setHgrow(lines, Priority.ALWAYS);
            }
            // A cell that showed a security before has the lines alone.
            if (lines.getParent() != offer) offer.getChildren().setAll(lines, kind);
            name.setText(entry.title());
            details.setText(entry.details());
            details.setManaged(!entry.details().isEmpty());
            kind.setText(entry.kind());
            setTooltip(entry.details().isEmpty() ? null : new Tooltip(entry.title() + "\n" + entry.details()));
            setGraphic(offer);
        }
    }
}
