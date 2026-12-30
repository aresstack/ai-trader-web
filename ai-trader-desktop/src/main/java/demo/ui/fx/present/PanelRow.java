package demo.ui.fx.present;

import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;

/** One row of a window, whether it stands in a table or is drawn as a card. */
interface PanelRow extends Look.Found {
    /** As one click on it does. */
    void select();

    /** Where it is; the window scrolls to it. */
    Presentable.Spot spot();

    /** What a right-click goes to; null while it is not on screen. */
    Node node();

    /** What a right-click on it opens, as far as that is known before; or null. */
    ContextMenu menu();

    /** "Zeile 2 in Orders" */
    String place();

    /** What it says. */
    String text();

    @Override default String show() {
        Presentable.Spot spot = spot();
        Spotlight.get().show(spot.node(), spot.area(), null);
        return "Hervorgehoben: " + place() + ": " + text();
    }

    /** @param index counted from 0 */
    record OfTable(Grid grid, int index) implements PanelRow {
        @Override public void select() {
            grid.select(index);
        }

        @Override public Presentable.Spot spot() {
            return grid.spot(index);
        }

        @Override public Node node() {
            return grid.cell(index);
        }

        @Override public ContextMenu menu() {
            return grid.menu();
        }

        @Override public String place() {
            return "Zeile " + (index + 1) + " in " + grid.name();
        }

        @Override public String text() {
            return String.join(" | ", grid.row(index));
        }
    }

    /** @param index counted from 0 */
    record AsCard(PanelReader.Card card, int index) implements PanelRow {
        @Override public void select() {
            Node node = card.node();
            Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                    false, false, false, false, false, false, false, false, false, true, new PickResult(node, 0, 0)));
        }

        @Override public Presentable.Spot spot() {
            return new Presentable.Spot(card.node(), card.node()::getLayoutBounds);
        }

        @Override public Node node() {
            return card.node();
        }

        @Override public ContextMenu menu() {
            return null;
        }

        @Override public String place() {
            return "Karte " + (index + 1);
        }

        @Override public String text() {
            return card.text();
        }
    }
}
