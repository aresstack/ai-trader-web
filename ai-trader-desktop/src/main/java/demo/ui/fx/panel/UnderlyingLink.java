package demo.ui.fx.panel;

import com.aresstack.aitrader.application.chart.ShortName;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Tooltip;

import java.util.Optional;

/**
 * From a warrant to the same window about what it follows, because that is where the trading is. It leaves where nothing would
 * be there: nobody trades an index itself.
 */
final class UnderlyingLink extends Hyperlink {
    private final FxWorkspace workspace;
    private final PanelKind kind;
    private final String what;
    private ProductLink link;
    private boolean offered = true;

    /** @param what the window shows, e.g. "Umsätze" */
    UnderlyingLink(FxWorkspace workspace, PanelKind kind, String what) {
        this.workspace = workspace;
        this.kind = kind;
        this.what = what;
        getStyleClass().add("link-button");
        setFocusTraversable(false);
        setId("underlying-" + kind.name().toLowerCase(java.util.Locale.ROOT));
        setTooltip(new Tooltip("Öffnet ein eigenes Fenster dafür."));
        AdvisorMay.press(this);
        setOnAction(event -> open());
        managedProperty().bind(visibleProperty());
        about(null);
    }

    void about(ProductLink now) {
        link = now;
        setText(words().orElse(""));
        setVisited(false);
        offered(offered);
    }

    /** Whether the way belongs here right now; the window may offer it in another place. */
    void offered(boolean here) {
        offered = here;
        setVisible(here && !getText().isEmpty());
    }

    private Optional<Instrument> share() {
        return Optional.ofNullable(link).filter(ProductLink::product).flatMap(ProductLink::underlying).filter(share -> !share.isIndex());
    }

    /** What the link says, e.g. "Umsätze von Demo Industrie zeigen"; empty when it leads nowhere. */
    Optional<String> words() {
        return share().map(share -> what + " von " + ShortName.of(share) + " zeigen");
    }

    void open() {
        share().ifPresent(share -> workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(kind, share, link.listing().orElse(null))));
        setVisited(false);
    }
}
