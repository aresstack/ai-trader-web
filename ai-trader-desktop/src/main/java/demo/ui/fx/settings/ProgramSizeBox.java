package demo.ui.fx.settings;

import demo.ui.fx.theme.ProgramSize;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.stage.Screen;
import javafx.stage.Window;

import java.util.List;

/**
 * How large the program is drawn from its next start on. A size the screen has no room for is listed but greyed
 * out, neither the mouse nor the keyboard can take it.
 */
final class ProgramSizeBox extends ComboBox<Integer> {
    private Screen screen = Screen.getPrimary();

    ProgramSizeBox() {
        setId("program-size");
        getItems().setAll(ProgramSize.CHOICES);
        setCellFactory(list -> new Entry(true));
        setButtonCell(new Entry(false));
        // Only as wide as a size; the list is wider when it has to say why one cannot be taken.
        setPrefWidth(90);
        setValue(ProgramSize.chosen());
        setDisable(!ProgramSize.possible());
        valueProperty().addListener((observable, before, percent) -> {
            if (percent != null && percent != ProgramSize.chosen() && !ProgramSize.fits(percent, screen)) setValue(before);
        });
    }

    /** Looks which screen the choice stands on; its room decides what can be chosen. */
    void measure() {
        Window window = getScene() == null ? null : getScene().getWindow();
        if (window == null) return;
        List<Screen> here = Screen.getScreensForRectangle(window.getX() + window.getWidth() / 2, window.getY() + window.getHeight() / 2, 1, 1);
        if (!here.isEmpty()) screen = here.getFirst();
    }

    void save() {
        if (getValue() != null && getValue() != ProgramSize.chosen()) ProgramSize.choose(getValue());
    }

    private final class Entry extends ListCell<Integer> {
        private final boolean inList;

        private Entry(boolean inList) {
            this.inList = inList;
        }

        @Override protected void updateItem(Integer percent, boolean empty) {
            super.updateItem(percent, empty);
            boolean shown = !empty && percent != null;
            boolean fits = !shown || ProgramSize.fits(percent, screen);
            setText(!shown ? null : percent + " %" + (inList && !fits ? " (Bildschirm zu klein)" : ""));
            setDisable(inList && !fits);
        }
    }
}
