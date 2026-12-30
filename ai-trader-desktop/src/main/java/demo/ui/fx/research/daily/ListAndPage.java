package demo.ui.fx.research.daily;

import demo.ui.fx.ui.IconButton;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * A list, and beside it the page of the entry that was chosen. Where the window is too narrow for both the list lies over
 * the page and is opened with a button; it goes with a click beside it.
 */
public final class ListAndPage extends StackPane {
    /** Both together need at least this much. */
    private static final double BESIDE = 700;
    private static final PseudoClass OVER = PseudoClass.getPseudoClass("over");

    private final Region list;
    private final IconButton opener;
    private final BorderPane beside = new BorderPane();
    /** Takes the clicks beside the list while it lies over the page. */
    private final Region curtain = new Region();

    /** @param opener shows the list in a narrow window; the page has a place for it, and in a wide one it is not visible */
    public ListAndPage(Region list, Node page, IconButton opener) {
        this.list = list;
        this.opener = opener;
        getStyleClass().add("list-and-page");
        setMinSize(0, 0);
        list.getStyleClass().add("side-list");
        opener.setOnAction(event -> open(!list.isVisible()));
        curtain.getStyleClass().add("curtain");
        curtain.setOnMousePressed(event -> open(false));
        beside.setCenter(page);
        getChildren().add(beside);
        arrange(true);
        widthProperty().addListener((observable, before, width) -> arrange(width.doubleValue() >= BESIDE));
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ESCAPE || !curtain.isVisible() || curtain.getParent() == null) return;
            open(false);
            event.consume();
        });
    }

    private void arrange(boolean wide) {
        if (wide == (list.getParent() == beside) && list.getParent() != null) return;
        beside.setLeft(null);
        getChildren().removeAll(curtain, list);
        list.pseudoClassStateChanged(OVER, !wide);
        opener.setVisible(!wide);
        if (wide) {
            list.setVisible(true);
            beside.setLeft(list);
        } else {
            StackPane.setAlignment(list, Pos.CENTER_LEFT);
            getChildren().addAll(curtain, list);
            open(false);
        }
    }

    /** Opens or closes the list over the page; beside the page it always stands open. */
    public void open(boolean open) {
        if (list.getParent() == beside) return;
        list.setVisible(open);
        curtain.setVisible(open);
    }
}
