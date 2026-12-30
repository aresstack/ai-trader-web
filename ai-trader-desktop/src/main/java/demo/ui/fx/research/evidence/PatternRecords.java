package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.analysis.evidence.PatternSubjects;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.product.ProductKinds;
import demo.ui.fx.ui.Ui;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.stage.Popup;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * What a chart says about how often its patterns were right: a short line for the box at a symbol, an entry for its
 * menu and the figure behind every pattern in the list. All are about daily candles of a security with a price of its
 * own, because that is measured.
 */
public final class PatternRecords {
    /**
     * How often a pattern was right, as the list of all patterns says it.
     *
     * @param text       "54 % (52 %)", in brackets without the pattern; a dash where nothing can be said
     * @param lead       how many more of a hundred cases were right than without the pattern; NaN where nothing can be said
     * @param measurable whether the price moved otherwise than usual by more than chance
     * @param fits       false where it was measured with other tolerances or on other candles than the chart shows
     * @param more       the statement in full, with a line about warrants for somebody who trades them
     */
    public record Rate(String text, double lead, boolean measurable, boolean fits, String more) {
        /** The ones that were right by more than chance, then the others, each by their lead; the ones without a statement last. */
        public static final Comparator<Rate> BEST_FIRST = Comparator.comparing((Rate rate) -> !(rate.measurable && rate.lead > 0))
                .thenComparing(rate -> Double.isNaN(rate.lead) ? Double.POSITIVE_INFINITY : -rate.lead);
    }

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

    /** "Trefferquote 54% (sonst 52%)"; empty where nothing can be said. Answers at once. */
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

    /**
     * What the list says behind its patterns; without the ones that were not measured. For a formation it is how
     * the price went on after it was left on the expected side. Answers at once.
     */
    public Map<PatternKind, Rate> rates(AggregationPeriod period) {
        Evidence evidence = services.findOr(Evidence.class, Evidence.none());
        Situation situation = evidence.situation(isin());
        String reservation = reservation(evidence, period);
        boolean warrants = EvidenceCard.warrants(services);
        Map<PatternKind, Rate> rates = new EnumMap<>(PatternKind.class);
        for (PatternKind kind : PatternKind.values()) {
            evidence.closest(signal(kind), situation).ifPresent(report -> rates.put(kind, rate(report, reservation, warrants)));
        }
        return rates;
    }

    /** Opens the card with all figures of a pattern beside the list. */
    public Optional<Popup> open(PatternKind kind, Node list) {
        return EvidenceCard.openBeside(services, list, signal(kind), isin());
    }

    /** Told on the UI thread after new results. */
    public Subscription observe(Runnable changed) {
        return services.findOr(Evidence.class, Evidence.none()).observe(() -> Platform.runLater(changed));
    }

    private static Rate rate(EvidenceReport report, String reservation, boolean warrants) {
        Outcome outcome = report.headline();
        Expectation expectation = report.subject().expectation();
        boolean said = outcome.enough() && expectation != Expectation.OPEN;
        double hits = outcome.hits(expectation), usual = outcome.usualHits(expectation);
        String warrant = warrants ? EvidenceText.warrant(report, outcome) : "";
        return new Rate(said ? EvidenceText.share(hits) + " (" + EvidenceText.share(usual) + ")" : "–", said ? hits - usual : Double.NaN,
                outcome.verdict() == Verdict.BETTER || outcome.verdict() == Verdict.WORSE, reservation.isEmpty(),
                Ui.unitsKept(report.subject().label() + "\n" + (reservation.isEmpty() ? "" : reservation + "\n") + EvidenceText.sentence(report) + "\n"
                        + (warrant.isEmpty() ? "" : warrant + "\n") + EvidenceText.basisLine(report)));
    }

    /** Why the figures are not quite about what the chart shows; empty when they are. */
    private String reservation(Evidence evidence, AggregationPeriod period) {
        if (ProductKinds.derived(shown.get())) return "Gemessen an Aktien, nicht an Scheinen.";
        if (period != AggregationPeriod.ONE_DAY) return "Gemessen an Tageskerzen, nicht an Kerzen wie in diesem Chart.";
        return evidence.current() ? "" : "Noch nach den bisherigen Regeln gemessen.";
    }

    private static String signal(PatternKind kind) {
        return PatternSubjects.acting(kind, kind.direction() != PatternDirection.BEARISH);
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
