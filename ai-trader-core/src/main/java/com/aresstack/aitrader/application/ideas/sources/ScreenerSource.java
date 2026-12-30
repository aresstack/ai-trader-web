package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Shares the user's own screener selects at the moment. It only supports: what the screener looks for is the user's business. */
public final class ScreenerSource implements IdeaSource {
    public static final String ID = "screener";
    private final Supplier<ScreenerHits> hits;

    public ScreenerSource(Supplier<ScreenerHits> hits) {
        this.hits = hits;
    }

    @Override public String id() {
        return ID;
    }

    @Override public String name() {
        return "Eigene Screener";
    }

    @Override public String description() {
        return "Aktien, die dein Screener gerade auswählt.";
    }

    @Override public Search begin(IdeaRun run) {
        ScreenerHits selected = hits.get();
        List<Candidate> found = new ArrayList<>();
        return new Search() {
            @Override public void look(IdeaStock stock) {
                // The screener knows American tickers only.
                if (!"us".equals(stock.security().market()) || !selected.contains(stock.security().symbol())) return;
                String text = selected.profile().isBlank() ? "Dein Screener wählt sie gerade aus." : "Dein Screener „" + selected.profile() + "“ wählt sie gerade aus.";
                found.add(Candidate.support(ID, stock.security(), IdeaDirection.RISING)
                        .because(new IdeaReason(ID, ReasonOrigin.CHART, text, "Eigener Screener", 10)).build());
            }

            @Override public List<Candidate> finish() {
                return found;
            }
        };
    }
}
