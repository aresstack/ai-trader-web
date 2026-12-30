package demo.ui.fx.practice;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.util.List;

/**
 * What the order ticket shows in place of its form while an index is in focus: nobody can buy an index, but the
 * products on it. While practising the best ones for the user's way of trading are one click away, with pieces, target
 * and stop filled in; in any depot the two searches are.
 */
public final class IndexOffer extends VBox {
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final PracticeDesk desk;
    private final FlowPane ways = new FlowPane(6, 6);
    private Instrument index;
    private Listing listing;
    private boolean practising;

    /** @param desk null where there is no practice account */
    public IndexOffer(DesktopContext context, FxWorkspace workspace, PracticeDesk desk) {
        super(8);
        this.context = context;
        this.workspace = workspace;
        this.desk = desk;
        setId("order-index");
        Label reason = new Label("Einen Index kann man nicht kaufen, nur Produkte darauf.");
        reason.setWrapText(true);
        getChildren().addAll(reason, ways);
        managedProperty().bind(visibleProperty());
        setVisible(false);
    }

    /** @param shown null for a security that can be bought itself */
    public void show(Instrument shown, Listing venue) {
        setVisible(shown != null);
        listing = venue;
        boolean practice = desk != null && context.accountOverview().practising();
        // The menu may be open while prices or venues change.
        if (shown == null || index != null && index.id().equals(shown.id()) && practising == practice) return;
        index = shown;
        practising = practice;
        ways.getChildren().clear();
        if (practice) {
            ProductMenu.on(new InstrumentActions.Target(shown, venue, null, PanelKind.ORDER, this), desk, context, workspace::reportFailure)
                    .ifPresent(offers -> ways.getChildren().add(offers.button("Vorschläge", "Passende Scheine für das Übungskonto")));
        }
        for (PanelKind kind : List.of(PanelKind.WARRANTS, PanelKind.CERTIFICATES)) ways.getChildren().add(search(kind));
    }

    private Button search(PanelKind kind) {
        Button button = new Button(kind.label());
        button.setId("order-index-" + kind.id());
        button.setTooltip(new Tooltip(kind.label() + " auf " + index.name() + " suchen"));
        button.setOnAction(event -> search(workspace, kind, index, listing));
        return button;
    }

    /** Opens the search for this kind of product on a security. */
    static void search(FxWorkspace workspace, PanelKind kind, Instrument underlying, Listing listing) {
        workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, underlying, listing)).thenAccept(selected -> {
            if (selected.ok()) workspace.execute(WorkspaceCommand.OpenPanel.of(kind));
        });
    }
}
