package demo.ui.fx.ui;

import demo.ui.fx.toolwindow.Icons;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * A choice from a long list of names. Closed, it is a field that shows the chosen name and takes any other one
 * typed by hand. Opened, the field turns into a search: it is empty, a magnifier stands before it, and the list
 * below holds only the names that contain what is typed, anywhere and in any case. Arrow keys and Enter or a
 * click choose; Escape, a click elsewhere or leaving the field keep what was chosen before.
 *
 * <p>With favourites switched on every listed name has a star before it. A click on the star marks the name
 * without choosing it; marked names stand first in the list, in alphabetical order, and scroll with it.
 *
 * <p>With {@link #setOnlyListed} it is a drop-down like any other, only with a search: a click anywhere opens it, and
 * nothing but a listed name can be chosen.
 */
public final class SearchableChoice extends HBox {
    private static final PseudoClass FOCUSED = PseudoClass.getPseudoClass("contains-focus");
    private static final PseudoClass MARKED = PseudoClass.getPseudoClass("marked");
    private static final PseudoClass SEARCHING = PseudoClass.getPseudoClass("searching");
    private static final double ROW_HEIGHT = 24;
    private static final int MAX_ROWS = 12;

    private final TextField field = new TextField();
    private final Node glass = Icons.of(Icons.SEARCH, Ui.ICON_SIZE);
    private final StackPane arrow = new StackPane(Icons.of(Icons.CHEVRON_DOWN, Ui.ICON_SIZE));
    private final ListView<String> hits = new ListView<>();
    private final Label none = new Label();
    private final Popup popup = new Popup();
    private final ObservableList<String> items = FXCollections.observableArrayList();
    private final String searchPrompt;
    private final Set<String> favourites = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    private Consumer<Set<String>> onFavourites;
    private Consumer<String> onChosen = name -> { };
    private Runnable onOpening = () -> { };
    private Map<String, String> unavailable = Map.of();
    private boolean onlyListed;
    private String chosen = "";
    private String nothing = "Keine Einträge";
    private String empty = "";
    private boolean searching;
    private long closedAt;

    /** @param searchPrompt what the empty search field says, for example "Modell suchen" */
    public SearchableChoice(String searchPrompt) {
        super(2);
        this.searchPrompt = searchPrompt;
        getStyleClass().add("searchable-choice");
        setAlignment(Pos.CENTER_LEFT);
        setMaxWidth(Double.MAX_VALUE);
        glass.setMouseTransparent(true);
        glass.setVisible(false);
        glass.setManaged(false);
        HBox.setHgrow(field, Priority.ALWAYS);
        arrow.getStyleClass().add("choice-arrow");
        arrow.setMinWidth(Ui.CONTROL_HEIGHT);
        arrow.setMaxHeight(Double.MAX_VALUE);
        getChildren().addAll(glass, field, arrow);

        hits.getStyleClass().add("choice-hits");
        hits.setFixedCellSize(ROW_HEIGHT);
        hits.setFocusTraversable(false);
        none.getStyleClass().add("caption");
        hits.setPlaceholder(none);
        hits.setCellFactory(list -> new Row());
        VBox content = new VBox(hits);
        content.getStyleClass().addAll("search-popup", "choice-popup");
        popup.getContent().add(content);
        popup.setAutoHide(true);
        popup.setAutoFix(true);
        // A click elsewhere closes the list without choosing.
        popup.setOnHidden(event -> {
            closedAt = System.nanoTime();
            if (searching) leave(chosen);
        });

        // The arrow never takes the focus away from the field; a press on it right after the list closed by that
        // very press must not open it again.
        arrow.setOnMousePressed(event -> {
            if (event.getButton() != MouseButton.PRIMARY) return;
            event.consume();
            if (searching) {
                leave(chosen);
            } else if (System.nanoTime() - closedAt > 250_000_000L) {
                open();
            }
        });
        field.textProperty().addListener((observable, before, text) -> {
            if (searching) narrow(text);
        });
        field.focusedProperty().addListener((observable, before, focused) -> {
            pseudoClassStateChanged(FOCUSED, focused);
            if (!focused && searching) leave(chosen);
        });
        field.addEventFilter(KeyEvent.KEY_PRESSED, this::key);
        field.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (!onlyListed || searching || event.getButton() != MouseButton.PRIMARY) return;
            event.consume();
            if (System.nanoTime() - closedAt > 250_000_000L) open();
        });
        hits.setOnMouseClicked(event -> {
            String picked = hits.getSelectionModel().getSelectedItem();
            if (event.getButton() == MouseButton.PRIMARY && picked != null && event.isStillSincePress() && onRow(event.getPickResult().getIntersectedNode())) choose(picked);
        });
    }

    /** Whether a click hit a name that can be chosen, and not the scroll bar or a grey one. */
    private static boolean onRow(Node hit) {
        for (Node node = hit; node != null; node = node.getParent()) if (node instanceof ListCell<?> row) return !row.isEmpty();
        return false;
    }

    /** The names on offer, in the order they are listed. */
    public void setItems(List<String> names) {
        items.setAll(names);
        if (searching) narrow(field.getText());
    }

    /** Nothing can be typed by hand any more; the field shows what is chosen, and a click on it opens the list. */
    public void setOnlyListed() {
        onlyListed = true;
        field.setEditable(searching);
        field.setCursor(Cursor.DEFAULT);
        getStyleClass().add("only-listed");
    }

    /** Greys out the names that cannot be chosen now, each with the reason behind it in plain words. */
    public void setUnavailable(Map<String, String> reasons) {
        if (unavailable.equals(reasons)) return;
        unavailable = Map.copyOf(reasons);
        hits.refresh();
    }

    /** Called before the list opens, e.g. to say what cannot be chosen now. */
    public void setOnOpening(Runnable listener) {
        onOpening = listener;
    }

    /** Told whenever the user has chosen another name from the list. */
    public void setOnChosen(Consumer<String> listener) {
        onChosen = listener;
    }

    /** What the open list says while it is empty, for example that its names are still being asked for. */
    public void setNothing(String text) {
        nothing = text;
        if (searching) narrow(field.getText());
    }

    /** What the closed field says while nothing is chosen. */
    public void setPrompt(String text) {
        empty = text;
        if (!searching) field.setPromptText(text);
    }

    /**
     * Shows a star before every name. The listener hears the marked names after each click on a star, so they
     * can be kept and handed to other lists of the same kind.
     */
    public void enableFavourites(Consumer<Set<String>> listener) {
        onFavourites = listener;
        hits.refresh();
    }

    /** The marked names; they stand first in the list. */
    public void setFavourites(Collection<String> names) {
        favourites.clear();
        favourites.addAll(names);
        if (searching) relist();
    }

    public Set<String> favourites() {
        return Set.copyOf(favourites);
    }

    /** Marks a name or takes the mark away, as a click on its star does. */
    public void toggleFavourite(String name) {
        if (!favourites.remove(name)) favourites.add(name);
        if (searching) relist();
        if (onFavourites != null) onFavourites.accept(favourites());
    }

    /** Lists again after a star changed, without the rows running away under the mouse. */
    private void relist() {
        String selected = hits.getSelectionModel().getSelectedItem();
        int top = firstVisibleRow();
        narrow(field.getText());
        hits.getSelectionModel().clearSelection();
        if (selected != null && hits.getItems().contains(selected)) hits.getSelectionModel().select(selected);
        if (top > 0) hits.scrollTo(Math.min(top, hits.getItems().size() - 1));
    }

    private int firstVisibleRow() {
        if (hits.lookup(".virtual-flow") instanceof javafx.scene.control.skin.VirtualFlow<?> flow
                && flow.getFirstVisibleCell() != null) {
            return flow.getFirstVisibleCell().getIndex();
        }
        return 0;
    }

    public List<String> getItems() {
        return List.copyOf(items);
    }

    /** The chosen name, or what was typed by hand; while the list is open, what was chosen before. */
    public String getText() {
        String text = searching ? chosen : field.getText();
        return text == null ? "" : text.strip();
    }

    public void setText(String text) {
        chosen = text == null ? "" : text;
        if (!searching) field.setText(chosen);
    }

    public boolean isSearching() {
        return searching;
    }

    /** The field, for tests and for callers that react to typing. */
    public TextField textField() {
        return field;
    }

    /** The names currently listed below the search. */
    public List<String> listed() {
        return List.copyOf(hits.getItems());
    }

    /** Turns the field into the search and shows the list. */
    public void open() {
        if (searching || isDisabled()) return;
        onOpening.run();
        chosen = field.getText() == null ? "" : field.getText();
        searching = true;
        pseudoClassStateChanged(SEARCHING, true);
        glass.setVisible(true);
        glass.setManaged(true);
        field.setEditable(true);
        field.setPromptText(searchPrompt);
        field.setText("");
        field.requestFocus();
        narrow("");
        // Start at what is chosen, so the arrow keys continue from there.
        int at = hits.getItems().indexOf(chosen.strip());
        if (at >= 0) {
            hits.getSelectionModel().select(at);
            hits.scrollTo(Math.max(0, at - 2));
        }
        showPopup();
    }

    private void leave(String value) {
        searching = false;
        chosen = value == null ? "" : value;
        pseudoClassStateChanged(SEARCHING, false);
        glass.setVisible(false);
        glass.setManaged(false);
        field.setPromptText(empty);
        field.setEditable(!onlyListed);
        field.setText(chosen);
        field.positionCaret(chosen.length());
        if (popup.isShowing()) popup.hide();
    }

    private void choose(String name) {
        boolean other = !name.equals(chosen);
        leave(name);
        if (other) onChosen.accept(name);
    }

    private void key(KeyEvent event) {
        KeyCode code = event.getCode();
        if (!searching) {
            if (code == KeyCode.DOWN || code == KeyCode.UP || code == KeyCode.F4) {
                open();
                event.consume();
            }
            return;
        }
        switch (code) {
            case DOWN -> move(1);
            case UP -> move(-1);
            case PAGE_DOWN -> move(MAX_ROWS - 1);
            case PAGE_UP -> move(1 - MAX_ROWS);
            case ENTER -> {
                String picked = hits.getSelectionModel().getSelectedItem();
                String typed = field.getText() == null ? "" : field.getText().strip();
                // Nothing listed: the typed name itself is taken, so a model the service does not list stays possible.
                if (picked != null) choose(picked);
                else if (typed.isEmpty()) leave(chosen);
                else if (!onlyListed && hits.getItems().isEmpty()) choose(typed);
            }
            case ESCAPE -> leave(chosen);
            default -> {
                return;
            }
        }
        event.consume();
    }

    private void move(int by) {
        int count = hits.getItems().size();
        if (count == 0) return;
        int at = hits.getSelectionModel().getSelectedIndex();
        int next = at < 0 ? (by > 0 ? 0 : count - 1) : Math.max(0, Math.min(count - 1, at + by));
        while (next >= 0 && next < count && unavailable.containsKey(hits.getItems().get(next))) next += by > 0 ? 1 : -1;
        if (next < 0 || next >= count) return;
        hits.getSelectionModel().select(next);
        hits.scrollTo(Math.max(0, next - MAX_ROWS / 2));
    }

    private void narrow(String typed) {
        List<String> found = matching(favouritesFirst(items, favourites), typed);
        hits.getSelectionModel().clearSelection();
        hits.getItems().setAll(found);
        String text = typed == null ? "" : typed.strip();
        // Once something is typed the first hit is ready for Enter.
        if (!text.isEmpty()) found.stream().filter(name -> !unavailable.containsKey(name)).findFirst().ifPresent(hits.getSelectionModel()::select);
        none.setText(text.isEmpty() ? nothing : onlyListed ? "Kein Treffer" : "Kein Treffer. Enter übernimmt „" + text + "“.");
        hits.setPrefHeight(Math.max(1, Math.min(MAX_ROWS, found.size())) * ROW_HEIGHT + 2);
    }

    /** The names that contain every word of the typed text, anywhere and in any case, in their given order. */
    public static List<String> matching(List<String> names, String typed) {
        String[] words = typed == null ? new String[0] : typed.strip().toLowerCase(Locale.ROOT).split("\\s+");
        List<String> found = new ArrayList<>();
        for (String name : names) {
            String lower = name.toLowerCase(Locale.ROOT);
            boolean all = true;
            for (String word : words) {
                if (!lower.contains(word)) {
                    all = false;
                    break;
                }
            }
            if (all) found.add(name);
        }
        return found;
    }

    /** The marked names in alphabetical order, then the others in their given order. */
    public static List<String> favouritesFirst(List<String> names, Collection<String> marked) {
        if (marked.isEmpty()) return names;
        List<String> first = new ArrayList<>();
        List<String> others = new ArrayList<>();
        for (String name : names) (marked.contains(name) ? first : others).add(name);
        first.sort(String.CASE_INSENSITIVE_ORDER);
        first.addAll(others);
        return first;
    }

    /** One listed name, with its star when favourites are on. */
    private final class Row extends ListCell<String> {
        private final StackPane star = new StackPane(Icons.of(Icons.STAR, Ui.ICON_SIZE));

        Row() {
            star.getStyleClass().add("choice-star");
            star.setMinSize(ROW_HEIGHT, ROW_HEIGHT - 2);
            // The star marks; it neither selects the row nor chooses the name.
            star.setOnMousePressed(javafx.event.Event::consume);
            star.setOnMouseReleased(javafx.event.Event::consume);
            star.setOnMouseClicked(event -> {
                event.consume();
                if (event.getButton() == MouseButton.PRIMARY && getItem() != null) toggleFavourite(getItem());
            });
            setGraphicTextGap(2);
        }

        @Override protected void updateItem(String name, boolean empty) {
            super.updateItem(name, empty);
            String reason = empty || name == null ? null : unavailable.get(name);
            setDisable(reason != null);
            if (empty || name == null) {
                setText(null);
                setGraphic(null);
                return;
            }
            setText(reason == null || reason.isBlank() ? name : name + " (" + reason + ")");
            boolean marked = favourites.contains(name);
            star.pseudoClassStateChanged(MARKED, marked);
            setGraphic(onFavourites == null ? null : star);
        }
    }

    private void showPopup() {
        if (getScene() == null || getScene().getWindow() == null) return;
        var bounds = localToScreen(getBoundsInLocal());
        if (bounds == null) return;
        hits.setPrefWidth(bounds.getWidth() - 8);
        if (!popup.isShowing()) popup.show(this, bounds.getMinX(), bounds.getMaxY() + 2);
    }
}
