package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import com.aresstack.aitrader.domain.pullback.SimilarCases;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Why a share that looks cheap has fallen. Fallen with its whole branch it may come back; fallen because the company
 * cut its outlook it is not cheap but worth less. The reasons and the comparison with similar falls are those of the
 * window "Rücksetzer".
 */
public final class FallSource implements IdeaSource {
    public static final String ID = "fall";
    /** Below the highest close of the last three months, in percent; less is no fall. */
    private static final double FALLEN = 7;
    private static final int SESSIONS = 63;
    private static final int LATER = 20;
    /** Percentage points beyond the usual that are worth a word. */
    private static final double EDGE = 0.5;

    /** Explains a fall; may take some seconds. Empty when nobody can. */
    @FunctionalInterface
    public interface Falls {
        Optional<PullbackCase> explain(IdeaSecurity security);
    }

    private final Falls falls;

    public FallSource(Falls falls) {
        this.falls = falls;
    }

    @Override public String id() {
        return ID;
    }

    @Override public String name() {
        return "Grund des Rückgangs";
    }

    @Override public String description() {
        return "Warum eine gefallene Aktie gefallen ist, und was aus ähnlichen Rückgängen wurde.";
    }

    @Override public Stage stage() {
        return Stage.NARROW;
    }

    @Override public Search begin(IdeaRun run) {
        List<Candidate> found = new ArrayList<>();
        return new Search() {
            @Override public void look(IdeaStock stock) {
                if (belowHigh(stock) < FALLEN) return;
                falls.explain(stock.security()).ifPresent(fall -> {
                    Candidate.Builder idea = Candidate.support(ID, stock.security(), IdeaDirection.RISING);
                    judge(fall, idea);
                    if (!idea.empty()) found.add(idea.build());
                });
            }

            @Override public List<Candidate> finish() {
                return found;
            }
        };
    }

    private static double belowHigh(IdeaStock stock) {
        List<DailyBar> bars = stock.bars();
        double high = 0;
        for (DailyBar bar : bars.subList(Math.max(0, bars.size() - SESSIONS), bars.size())) high = Math.max(high, bar.close().doubleValue());
        return high <= 0 ? 0 : (1 - stock.price().orElseThrow().doubleValue() / high) * 100;
    }

    private static void judge(PullbackCase fall, Candidate.Builder idea) {
        if (fall.pullback().noLoss()) {
            idea.but(new IdeaReason(ID, ReasonOrigin.COMPANY, "Der niedrigere Kurs kommt vom " + fall.pullback().adjustment().kind().label()
                    + " und ist kein Rabatt.", "Unternehmenstermine", 10));
            return;
        }
        fall.pullback().finding().leading().ifPresent(cause -> cause(cause, idea));
        similar(fall.pullback().cases(), idea);
    }

    private static void cause(PullbackCause cause, Candidate.Builder idea) {
        CauseReport report = cause.report().orElse(null);
        String basis = report == null ? "Kurse der Vergleichswerte" : report.source() + ", " + IdeaText.day(report.day(), null);
        String link = report == null ? "" : report.url();
        switch (cause.kind().reach()) {
            case PASSING -> idea.because(new IdeaReason(ID, cause.kind() == CauseKind.SECTOR ? ReasonOrigin.SECTOR : ReasonOrigin.NEWS,
                    cause.kind() == CauseKind.SECTOR ? "Gefallen ist die ganze Branche, nicht nur diese Aktie." : "Gefallen ist der ganze Markt, nicht nur diese Aktie.",
                    basis, 12, link));
            case COMPANY -> idea.but(new IdeaReason(ID, ReasonOrigin.NEWS, "Grund des Rückgangs: " + cause.kind().label() + ". „" + cause.text() + "“", basis, 6, link));
            case LASTING -> idea.but(new IdeaReason(ID, ReasonOrigin.NEWS, "Der Rückgang hat einen bleibenden Grund, " + cause.kind().label() + ": „" + cause.text() + "“", basis, 13, link));
            case NONE -> { }
        }
    }

    private static void similar(SimilarCases cases, Candidate.Builder idea) {
        if (cases == null || !cases.enough()) return;
        SimilarCases.Outcome later = cases.after(LATER).filter(outcome -> outcome.count() >= SimilarCases.ENOUGH).orElse(null);
        if (later == null || Math.abs(later.edge()) < EDGE) return;
        String text = "Nach ähnlichen Rückgängen lag der Kurs " + LATER + " Handelstage später im Mittel bei " + IdeaText.percent(later.mean()) + ", üblich sind "
                + IdeaText.percent(later.usualMean()) + ".";
        String basis = IdeaText.number(later.count(), 0) + " frühere Fälle" + (cases.basis().isBlank() ? "" : ", " + cases.basis());
        if (later.edge() > 0 && later.mean() > 0) idea.because(new IdeaReason(ID, ReasonOrigin.CHART, text, basis, 12));
        else if (later.edge() < 0) idea.but(new IdeaReason(ID, ReasonOrigin.CHART, text, basis, 7));
    }
}
