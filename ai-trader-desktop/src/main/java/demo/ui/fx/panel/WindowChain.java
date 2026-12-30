package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketScope;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.ui.WindowTitle;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.geometry.Side;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The chain at the left of a window's title bar. It says what the window has in common with the others, and its
 * menu changes that. A window that shows an instrument
 * <ul>
 * <li>follows the one the user works in, with a plain chain,</li>
 * <li>shows what the other windows of its colour show, with a coloured one,</li>
 * <li>has an instrument of its own, with one that is crossed out.</li>
 * </ul>
 * With a list it is the same the other way round: what the user picks there, or narrows it to, is meant for all
 * linked windows, for those of the colour, or for no other one. With tabs it is the chain of the tab in front.
 */
final class WindowChain extends Chain {
    private final ContextMenu menu = new ContextMenu();
    private PanelState state;

    WindowChain(PanelState state, FxWorkspace workspace, UnaryOperator<Instrument> known) {
        super(workspace, known);
        setId("window-link-" + state.panelId());
        setFocusTraversable(true);
        setAccessibleText("Verknüpfung");
        AdvisorMay.choose(this, this::menuItems).setOnAction(event -> openMenu());
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ENTER && event.getCode() != KeyCode.DOWN) return;
            openMenu();
            event.consume();
        });
        apply(state);
    }

    /** Shows how the window is linked now. */
    void apply(PanelState updated) {
        state = updated;
        wear(state.group());
    }

    @Override String explanation() {
        if (!state.kind().instrumentBound()) return ofAList();
        if (followsFocus()) {
            return FOLLOW + workspace.leadingWindow().filter(leader -> !leader.panelId().equals(state.panelId()))
                    .map(leader -> ": " + WindowTitle.text(name(workspace.instrument(leader.selectionGroup())), leader.kind().label())).orElse("");
        }
        return colour().map(colour -> GROUP + colour.label() + ": zeigt dasselbe Wertpapier wie alle Fenster dieser Farbe")
                .orElse(UNLINKED + ": behält sein eigenes Wertpapier");
    }

    private String ofAList() {
        if (followsFocus()) return LINKED + ": Was du hier wählst, gilt für alle verknüpften Fenster";
        return colour().map(colour -> GROUP + colour.label() + ": Was du hier wählst, gilt für die Fenster dieser Farbe")
                .orElse(UNLINKED + (state.kind().narrowedBy().isEmpty() ? ": Was du hier wählst, ändert kein anderes Fenster"
                        : ": behält seine eigene Auswahl"));
    }

    void openMenu() {
        menu.getItems().setAll(menuItems());
        menu.show(this, Side.BOTTOM, 0, 0);
    }

    void close() {
        menu.hide();
    }

    @Override List<MenuItem> menuItems() {
        boolean list = !state.kind().instrumentBound();
        MarketScope scope = workspace.state().scopeOf(state);
        List<MenuItem> items = links(list ? LINKED : FOLLOW, colour -> wears(colour) ? shown(workspace.instrument(state.selectionGroup()), scope)
                : shown(workspace.instrumentOf(colour, state.panelId()), workspace.scopeOf(colour, state.panelId()).only(state.kind().narrowedBy())));
        if (list) {
            // It keeps the place and the line of business it is narrowed to; an instrument it only passes on.
            items.add(unlinked(scope.name(), !linked(), () -> link(null)));
            return items;
        }
        Optional<Instrument> shown = workspace.instrument(state.selectionGroup());
        Optional<Instrument> own = workspace.instrument(PanelState.ownGroup(state.panelId()));
        // The instrument the window had last when it was unlinked; without one it keeps what it shows.
        items.add(unlinked(shown(own.or(() -> shown), scope), !linked(), () -> link(null)));
        boolean other = linked() && own.isPresent() && shown.filter(now -> !now.sameAs(own.get())).isPresent();
        if (other) items.add(unlinked(shown(shown, scope), false, () -> workspace.execute(new WorkspaceCommand.LinkPanel(state.panelId(), null, true))));
        return items;
    }

    @Override void link(String group) {
        workspace.execute(new WorkspaceCommand.LinkPanel(state.panelId(), group, false));
    }

    private String shown(Optional<Instrument> instrument, MarketScope scope) {
        return Stream.of(name(instrument), scope.name()).filter(part -> !part.isEmpty()).collect(Collectors.joining(", "));
    }
}
