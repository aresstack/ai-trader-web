package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import demo.ui.fx.ui.TitleLead;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.event.Event;
import javafx.geometry.Pos;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;

/** What every window with a list has before its name in the title bar: the chain and what the list is narrowed to. */
final class ListTitle extends HBox implements TitleLead {
    private final WindowChain chain;
    private final ScopeChips chips;

    ListTitle(WindowChain chain, ScopeChips chips) {
        super(4, chain, chips);
        this.chain = chain;
        this.chips = chips;
        getStyleClass().add("list-title");
        setAlignment(Pos.CENTER_LEFT);
        // Two quick clicks in here are not a double click on the bar, which would maximize the window.
        addEventHandler(MouseEvent.MOUSE_CLICKED, Event::consume);
    }

    WindowChain chain() {
        return chain;
    }

    ScopeChips chips() {
        return chips;
    }

    void apply(PanelState state) {
        chain.apply(state);
        chips.apply(state);
    }

    @Override public ReadOnlyBooleanProperty naming() {
        return chips.naming();
    }

    void close() {
        chain.close();
        chips.close();
    }
}
