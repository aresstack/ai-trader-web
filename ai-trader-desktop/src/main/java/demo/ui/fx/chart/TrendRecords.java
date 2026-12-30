package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.evidence.TrendSubjects;
import com.aresstack.aitrader.analysis.reference.TrendReading;
import com.aresstack.aitrader.analysis.reference.TrendWords;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.evidence.Situation;
import demo.ui.fx.research.evidence.EvidenceCard;
import javafx.scene.Node;

import java.util.Objects;

/** What became of trends like the one a chart tells: the sentence for its tooltip and the card with all figures. */
public final class TrendRecords {
    private final ResearchServices services;

    public TrendRecords(ResearchServices services) {
        this.services = Objects.requireNonNull(services, "services");
    }

    /** Empty where nothing is measured or too little for a statement. Answers at once. */
    String line(TrendReading reading, Instrument instrument) {
        if (!moves(reading)) return "";
        Evidence evidence = services.findOr(Evidence.class, Evidence.none());
        return evidence.closest(subject(reading), evidence.situation(instrument.isin()))
                .map(report -> TrendWords.record(reading.horizon(), report, instrument.type().strip().equalsIgnoreCase("Aktie"))).orElse("");
    }

    /** Opens the card with all figures under a node; does nothing for a trend that goes nowhere. */
    void open(TrendReading reading, Instrument instrument, Node under) {
        if (moves(reading)) EvidenceCard.open(services, under, subject(reading), instrument.isin());
    }

    private static boolean moves(TrendReading reading) {
        return reading.trend() == Situation.Trend.UP || reading.trend() == Situation.Trend.DOWN;
    }

    private static String subject(TrendReading reading) {
        return TrendSubjects.of(reading.horizon(), reading.trend() == Situation.Trend.UP);
    }
}
