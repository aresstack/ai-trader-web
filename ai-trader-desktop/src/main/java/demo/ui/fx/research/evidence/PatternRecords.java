package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.analysis.evidence.PatternSubjects;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductKinds;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * What a chart says about how often its patterns were right: a short line for the box at a symbol and an entry
 * for its menu. Both are about daily candles of a security with a price of its own, because that is measured.
 */
public final class PatternRecords {
    private final ResearchServices services;
    private final Node owner;
    private final Supplier<Instrument> shown;

    /**
     * @param owner where the card opens
     * @param shown the security in the chart; null while there is none
     */
    public PatternRecords(ResearchServices services, Node owner, Supplier<Instrument> shown) {
        this.services = Objects.requireNonNull(services, "services");
        this.owner = Objects.requireNonNull(owner, "owner");
        this.shown = Objects.requireNonNull(shown, "shown");
    }

    /** "Trefferquote 54 % (sonst 52 %)"; empty where nothing can be said. Answers at once. */
    public String line(PatternMatch match, AggregationPeriod period) {
        if (!missing(period).isEmpty()) return "";
        Evidence evidence = services.findOr(Evidence.class, Evidence.none());
        return evidence.closest(PatternSubjects.of(match), evidence.situation(isin())).map(EvidenceText::hitRate).orElse("");
    }

    /** Opens the card with all figures; greyed out, with the reason, where there can be none. */
    public MenuItem item(PatternMatch match, AggregationPeriod period) {
        MenuItem item = EvidenceCard.menuItem(services, owner, PatternSubjects.of(match), isin());
        String missing = missing(period);
        if (!missing.isEmpty()) {
            item.setText(item.getText() + " (" + missing + ")");
            item.setDisable(true);
        }
        return item;
    }

    private String isin() {
        Instrument instrument = shown.get();
        return instrument == null ? "" : instrument.isin();
    }

    private String missing(AggregationPeriod period) {
        if (ProductKinds.derived(shown.get())) return "nur beim Basiswert";
        return period == AggregationPeriod.ONE_DAY ? "" : "nur bei Tageskerzen";
    }
}
