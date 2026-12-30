package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.panel.InstrumentActions;
import javafx.scene.control.MenuItem;

import java.util.List;

/**
 * "Berater fragen" in the right-click menu of every security: the security goes to the advisor in front as an
 * attachment, and the advisor window offers questions that fit it.
 */
public final class AskAboutInstrument {
    /** The advisor's place in the common menu: the last entry. */
    private static final int ORDER = 600;

    private AskAboutInstrument() {
    }

    public static void install(ResearchServices services) {
        services.find(InstrumentActions.class).ifPresent(actions -> actions.register("advisor", ORDER, target -> {
            MenuItem ask = new MenuItem("Berater fragen");
            ask.setOnAction(event -> AdvisorComposer.get().attach(attachment(target)));
            return List.of(ask);
        }));
    }

    static AdvisorAttachment attachment(InstrumentActions.Target target) {
        Instrument instrument = target.instrument();
        StringBuilder details = new StringBuilder(instrument.name());
        if (!instrument.type().isBlank()) details.append(" · ").append(instrument.type());
        if (!instrument.isin().isBlank()) details.append(" · ISIN ").append(instrument.isin());
        if (!instrument.wkn().isBlank()) details.append(" · WKN ").append(instrument.wkn());
        if (target.listing() != null) details.append(" · Handelsplatz ").append(target.listing().venue());
        if (target.price() != null) details.append(" · angeklickter Kurs ").append(target.price().toPlainString());
        if (target.from() != null) details.append("\nAngeklickt im Fenster „").append(target.from().label()).append("“.");
        return new AdvisorAttachment(Suggestions.INSTRUMENT, instrument.name(), details.toString());
    }
}
