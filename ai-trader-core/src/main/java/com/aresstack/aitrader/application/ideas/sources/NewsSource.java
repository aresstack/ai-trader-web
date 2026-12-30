package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.MarketDays;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;

import java.time.LocalDate;
import java.util.Set;

/**
 * News about the company of the last weeks that speak clearly for it or against it. Only the most important good one
 * and the two most important bad ones are named, each with its headline, its publisher and its address.
 */
public final class NewsSource extends PageSource {
    public static final String ID = "news";
    private static final int DAYS = 14;
    private static final int MOST_BAD = 2;
    /** Somebody else's view and a move of the price are no news of the company. */
    private static final Set<NewsRanking.Topic> LIGHT = Set.of(NewsRanking.Topic.ADVICE, NewsRanking.Topic.MOVE, NewsRanking.Topic.PEOPLE);

    public NewsSource(CompanyPages pages) {
        super(pages);
    }

    @Override public String id() {
        return ID;
    }

    @Override public String name() {
        return "Nachrichten";
    }

    @Override public String description() {
        return "Meldungen der letzten zwei Wochen, deren Überschrift klar für oder gegen die Firma spricht.";
    }

    @Override void read(StockBriefing page, IdeaStock stock, LocalDate today, Candidate.Builder idea) {
        boolean praised = false;
        int bad = 0;
        for (NewsRanking.Ranked item : page.news()) {
            LocalDate day = item.time().atZone(MarketDays.of(stock.security().market()).zone()).toLocalDate();
            // Chart commentary and lists of shares weigh nothing.
            if (item.weight() <= 0 || day.isBefore(today.minusDays(DAYS)) || day.isAfter(today)) continue;
            HeadlineTone tone = HeadlineTone.of(item.headline());
            if (tone == HeadlineTone.OPEN || tone == HeadlineTone.GOOD && praised || tone == HeadlineTone.BAD && bad >= MOST_BAD) continue;
            boolean light = item.topic() != null && LIGHT.contains(item.topic());
            boolean old = day.isBefore(today.minusDays(DAYS / 2));
            int points = Math.max(3, (light ? 6 : tone == HeadlineTone.GOOD ? 14 : 11) - (old ? 4 : 0));
            IdeaReason reason = new IdeaReason(ID, ReasonOrigin.NEWS, (tone == HeadlineTone.GOOD ? "Gute Nachricht vom " : "Schlechte Nachricht vom ")
                    + IdeaText.day(day, today) + ": „" + item.headline() + "“",
                    (item.source().isBlank() ? "Nachrichten" : item.source()) + ", beurteilt nach der Überschrift", points, item.url());
            if (tone == HeadlineTone.GOOD) {
                idea.because(reason);
                praised = true;
            } else {
                idea.but(reason);
                bad++;
            }
        }
    }
}
