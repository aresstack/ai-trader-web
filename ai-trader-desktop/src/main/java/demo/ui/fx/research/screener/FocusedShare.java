package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The share the security in focus is about: the security itself, or what a warrant refers to. For windows about whole
 * markets, which show no single security but mark the one the user is busy with.
 */
public final class FocusedShare implements AutoCloseable {
    private final ProductLinks links;
    private final FxWorkspace workspace;
    private final Consumer<String> changed;
    private final Subscription events, terms;
    private String isin;

    /** @param changed gets the ISIN of the share whenever it is another one, null for none; called on the FX thread */
    public FocusedShare(DesktopContext context, FxWorkspace workspace, Consumer<String> changed) {
        this.links = links(context);
        this.workspace = workspace;
        this.changed = changed;
        events = workspace == null ? () -> { } : workspace.onEvent(event -> {
            if (event instanceof WorkspaceEvent.InstrumentSelected || event instanceof WorkspaceEvent.ListingSelected
                    || event instanceof WorkspaceEvent.PanelFocused || event instanceof WorkspaceEvent.LayoutReplaced) follow();
        });
        // What a warrant refers to may only become known after it was picked.
        terms = links.onChange(link -> Platform.runLater(this::follow));
        isin = current();
    }

    private static ProductLinks links(DesktopContext context) {
        return context == null || context.research() == null ? ProductLinks.none() : context.research().findOr(ProductLinks.class, ProductLinks.none());
    }

    /** The share in focus right now, whoever asks. */
    static Optional<Instrument> of(DesktopContext context, FxWorkspace workspace) {
        return (workspace == null ? Optional.<Selection>empty() : workspace.focusSelection()).map(Selection::instrument).map(links(context)::subject);
    }

    /** Null while no security has the focus. */
    public String isin() {
        return isin;
    }

    private String current() {
        return (workspace == null ? Optional.<Selection>empty() : workspace.focusSelection()).map(Selection::instrument).map(links::subject)
                .map(Instrument::isin).filter(code -> !code.isBlank()).orElse(null);
    }

    private void follow() {
        String now = current();
        if (Objects.equals(now, isin)) return;
        isin = now;
        changed.accept(now);
    }

    @Override public void close() {
        events.close();
        terms.close();
    }
}
