package demo.ui.fx.ui;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.skin.ComboBoxListViewSkin;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.Map;
import java.util.function.Function;

/**
 * A choice whose open list says something beside each value, e.g. how much is traded at a venue. That is needed only while
 * somebody looks at the list ({@link #lookedAtProperty}), here or in the menu that stands in for this choice where a title bar
 * has no room for it ({@link ControlMenu}). The closed box shows the chosen value alone and is no wider for the rest.
 */
public class NotedComboBox<T> extends CompactComboBox<T> {
    /** So wide is what stands beside the names; a longer note is cut. */
    private static final double ROOM = 132, GAP = 18;
    /** The air around a name in the closed box. */
    private static final double AIR = 10;

    /**
     * @param words a few words beside the value
     * @param faded there is little sense in choosing it now; it can be chosen all the same
     */
    public record Note(String words, boolean faded) {
        public static final Note NONE = new Note("", false);
    }

    private final ObjectProperty<Map<T, Note>> notes = new SimpleObjectProperty<>(this, "notes", Map.of());
    private final ReadOnlyBooleanWrapper lookedAt = new ReadOnlyBooleanWrapper(this, "lookedAt");
    private boolean inMenu;

    public NotedComboBox(Function<T, String> label) {
        super(label);
        setCellFactory(list -> new Entry());
        showingProperty().addListener((observable, before, showing) -> look());
    }

    /** What stands beside the values; one that is missing stands alone. */
    public final ObjectProperty<Map<T, Note>> notesProperty() {
        return notes;
    }

    final Note note(T value) {
        return notes.get().getOrDefault(value, Note.NONE);
    }

    /** Whether somebody sees the list of values right now. */
    public final ReadOnlyBooleanProperty lookedAtProperty() {
        return lookedAt.getReadOnlyProperty();
    }

    /** A menu shows the values in place of this choice. */
    final void inMenu(boolean showing) {
        inMenu = showing;
        look();
    }

    private void look() {
        lookedAt.set(isShowing() || inMenu);
    }

    /** The list gets its width before it opens: the notes may arrive later, and nothing is to jump then. */
    @Override public void show() {
        if (getSkin() instanceof ComboBoxListViewSkin<?> skin && skin.getPopupContent() instanceof Region list) list.setMinWidth(prefWidth(-1) + GAP + ROOM);
        super.show();
    }

    private final class Entry extends ListCell<T> {
        private final Label name = new Label(), note = new Label();
        private final HBox line = new HBox(GAP, name, note);
        private final ChangeListener<Map<T, Note>> written = (observable, before, now) -> write();

        Entry() {
            getStyleClass().add("noted-entry");
            name.setMinWidth(USE_PREF_SIZE);
            name.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(name, Priority.ALWAYS);
            note.getStyleClass().add("caption");
            note.setMaxWidth(ROOM);
            notes.addListener(new WeakChangeListener<>(written));
        }

        @Override protected void updateItem(T value, boolean empty) {
            super.updateItem(value, empty);
            setGraphic(empty || value == null ? null : line);
            write();
        }

        private void write() {
            T value = getItem();
            Note said = isEmpty() || value == null ? Note.NONE : note(value);
            if (value != null) name.setText(getConverter().toString(value));
            note.setText(said.words());
            StyleSwitch.set(this, "noted-faded", said.faded());
        }

        /** The box is as wide as the widest of these, and it shows the names only. The open list has more air; that must not widen the box. */
        @Override protected double computePrefWidth(double height) {
            return getItem() == null ? super.computePrefWidth(height) : name.prefWidth(-1) + AIR;
        }
    }
}
