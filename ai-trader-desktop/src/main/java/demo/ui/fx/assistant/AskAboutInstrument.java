package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.panel.InstrumentActions;
import javafx.application.Platform;
import javafx.scene.control.MenuItem;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * "Berater fragen" in the right-click menu of every security: the security goes to the advisor in front as an
 * attachment, and the advisor window offers questions that fit it. Without an attachment they fit the window the user
 * worked in last and the security chosen there.
 */
public final class AskAboutInstrument {
    /** The advisor's place in the common menu: the last entry. */
    private static final int ORDER = 600;
    /** Windows with many securities, where the user's click says which one it is about. */
    private static final Set<PanelKind> LISTS = Set.of(PanelKind.PORTFOLIO, PanelKind.POSITIONS, PanelKind.WATCHLIST);

    private AskAboutInstrument() {
    }

    public static void install(ResearchServices services) {
        services.find(InstrumentActions.class).ifPresent(actions -> actions.register("advisor", ORDER, target -> {
            MenuItem ask = new MenuItem("Berater fragen");
            ask.setOnAction(event -> {
                Optional<ProductQuestions> product = ProductQuestions.about(services, target.instrument());
                AdvisorAttachment attachment = attachment(target, product);
                product.ifPresentOrElse(about -> AdvisorComposer.get().attach(attachment, about.all()), () -> AdvisorComposer.get().attach(attachment));
            });
            return List.of(ask);
        }));
        // The questions name what is behind a warrant as soon as that is known.
        services.find(ProductLinks.class).ifPresent(links -> links.onChange(changed -> Platform.runLater(AdvisorComposer.get()::refresh)));
    }

    /**
     * A window with the security it is about, for the questions offered without an attachment. A warrant or certificate
     * brings its own ones along: in a window that shows it, and in a list where the user clicked it.
     *
     * @return empty once the window is gone
     */
    public static Optional<AdvisorComposer.View> view(ResearchServices services, WorkspaceState state, String panelId) {
        PanelState window = state.panel(panelId).orElse(null);
        if (window == null) return Optional.empty();
        PanelKind kind = window.face();
        // What the user picks in a list goes to the windows of its chain.
        Optional<Selection> chosen = LISTS.contains(kind) ? state.selection(window.pickGroup()) : state.subjectOf(panelId).filter(any -> kind.instrumentBound());
        Optional<AdvisorComposer.View> product = chosen.map(Selection::instrument).flatMap(instrument -> ProductQuestions.about(services, instrument)
                .map(about -> new AdvisorComposer.View(panelId, kind, window.label(), instrument.name(), about.details(), about.all())));
        return product.or(() -> Optional.of(new AdvisorComposer.View(panelId, kind, window.label(),
                state.subjectOf(panelId).map(shown -> shown.instrument().name()).orElse(null), "", List.of())));
    }

    static AdvisorAttachment attachment(InstrumentActions.Target target, Optional<ProductQuestions> product) {
        Instrument instrument = target.instrument();
        StringBuilder details = new StringBuilder(instrument.name());
        if (!instrument.type().isBlank()) details.append(" · ").append(instrument.type());
        if (!instrument.isin().isBlank()) details.append(" · ISIN ").append(instrument.isin());
        if (!instrument.wkn().isBlank()) details.append(" · WKN ").append(instrument.wkn());
        if (target.listing() != null) details.append(" · Handelsplatz ").append(target.listing().venue());
        if (target.price() != null) details.append(" · angeklickter Kurs ").append(target.price().toPlainString());
        product.ifPresent(about -> details.append("\n").append(about.details()));
        if (target.from() != null) details.append("\nAngeklickt im Fenster „").append(target.from().label()).append("“.");
        return new AdvisorAttachment(product.map(ProductQuestions::kind).orElse(Suggestions.INSTRUMENT), instrument.name(), details.toString());
    }
}
