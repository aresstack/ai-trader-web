package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.MarketDays;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A source that looks into the page of every security that stands out already, for what speaks for it or against it. */
abstract class PageSource implements IdeaSource {
    private final CompanyPages pages;

    PageSource(CompanyPages pages) {
        this.pages = pages;
    }

    @Override public final Stage stage() {
        return Stage.NARROW;
    }

    @Override public final Search begin(IdeaRun run) {
        List<IdeaStock> stocks = new ArrayList<>();
        return new Search() {
            @Override public void look(IdeaStock stock) {
                stocks.add(stock);
            }

            @Override public List<Candidate> finish() {
                List<Candidate> found = new ArrayList<>();
                Map<String, StockBriefing> known = pages.of(run, stocks.stream().map(IdeaStock::security).toList());
                for (IdeaStock stock : stocks) {
                    StockBriefing page = known.get(stock.security().key());
                    if (page == null) continue;
                    Candidate.Builder idea = Candidate.support(id(), stock.security(), IdeaDirection.RISING);
                    read(page, stock, MarketDays.today(stock.security().market(), run.now()), idea);
                    if (!idea.empty()) found.add(idea.build());
                }
                return found;
            }
        };
    }

    /** Adds reasons and objections for rising prices; leaves the idea empty when the page says nothing. */
    abstract void read(StockBriefing page, IdeaStock stock, LocalDate today, Candidate.Builder idea);
}
