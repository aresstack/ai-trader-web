package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.BusinessTrend;
import com.aresstack.aitrader.application.briefing.OpinionSummary;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.briefing.Valuation;
import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;

import java.time.LocalDate;
import java.util.OptionalDouble;

/** How the business goes, what the share costs and what the analysts think, in the words of "Aktie auf einen Blick". */
public final class CompanySource extends PageSource {
    public static final String ID = "company";
    private static final String FIGURES = "Geschäftszahlen der Firma";

    public CompanySource(CompanyPages pages) {
        super(pages);
    }

    @Override public String id() {
        return ID;
    }

    @Override public String name() {
        return "Unternehmen";
    }

    @Override public String description() {
        return "Geschäftszahlen, Bewertung und Analysten zu den Aktien, die aus anderen Gründen auffallen.";
    }

    @Override void read(StockBriefing page, IdeaStock stock, LocalDate today, Candidate.Builder idea) {
        business(page.business(), idea);
        valuation(page.valuation(), idea);
        analysts(page, stock, idea);
    }

    private static void business(BusinessTrend trend, Candidate.Builder idea) {
        BusinessTrend.Row revenue = trend.row(BusinessTrend.Kind.REVENUE).orElse(null);
        BusinessTrend.Row profit = trend.row(BusinessTrend.Kind.PROFIT).orElse(null);
        if (profit != null && profit.last().value().signum() <= 0) {
            idea.but(reason("Die Firma macht Verlust, " + profit.last().when() + " waren es " + profit.value() + ".", FIGURES, 8));
        } else if (revenue != null && profit != null) {
            if (up(revenue) && up(profit)) {
                boolean strong = revenue.direction() == BusinessTrend.Direction.STRONG_UP && profit.direction() == BusinessTrend.Direction.STRONG_UP;
                idea.because(reason((strong ? "Umsatz und Gewinn wachsen kräftig: " : "Umsatz und Gewinn wachsen: ") + figures(revenue, profit), FIGURES, strong ? 16 : 12));
            } else if (revenue.direction() == BusinessTrend.Direction.DOWN && profit.direction() == BusinessTrend.Direction.DOWN) {
                idea.but(reason("Umsatz und Gewinn sinken: " + figures(revenue, profit), FIGURES, 7));
            }
        }
        trend.row(BusinessTrend.Kind.DEBT).filter(row -> row.word().equals("sehr hoch"))
                .ifPresent(row -> idea.but(reason("Die Schulden sind sehr hoch, " + row.last().when() + " waren es " + row.value() + ".", FIGURES, 5)));
    }

    private static boolean up(BusinessTrend.Row row) {
        return row.direction() == BusinessTrend.Direction.UP || row.direction() == BusinessTrend.Direction.STRONG_UP;
    }

    private static String figures(BusinessTrend.Row revenue, BusinessTrend.Row profit) {
        String when = revenue.last().when();
        return "Umsatz " + figure(revenue) + ", Gewinn " + figure(profit) + ", " + (when.startsWith("im ") ? when : "Geschäftsjahr " + when) + ".";
    }

    private static String figure(BusinessTrend.Row row) {
        return row.value() + (row.change().isEmpty() ? "" : " (" + row.change() + ")");
    }

    private static void valuation(Valuation valuation, Candidate.Builder idea) {
        if (valuation.answer() != Valuation.Answer.CHEAP && valuation.answer() != Valuation.Answer.DEAR) return;
        boolean cheap = valuation.answer() == Valuation.Answer.CHEAP;
        Valuation.Level level = cheap ? Valuation.Level.CHEAPER : Valuation.Level.DEARER;
        for (Valuation.Measure measure : valuation.measures()) {
            if (measure.kind() == Valuation.Kind.DIVIDEND) continue;
            String compared = measure.againstPast() == level ? "in den letzten " + measure.years() + " Jahren waren " + BriefingText.number(measure.usual(), 1) + " üblich"
                    : measure.againstPeers() == level ? "ähnliche Werte stehen bei " + BriefingText.number(measure.peers(), 1) : "";
            if (compared.isEmpty()) continue;
            IdeaReason reason = reason((cheap ? "Eher günstig bewertet: " : "Eher teuer bewertet: ") + measure.number() + ", " + compared + ".", FIGURES, cheap ? 10 : 5);
            if (cheap) idea.because(reason);
            else idea.but(reason);
            return;
        }
    }

    private static void analysts(StockBriefing page, IdeaStock stock, Candidate.Builder idea) {
        OpinionSummary.Targets targets = page.opinions().targets();
        if (targets == null) return;
        OptionalDouble distance = targets.distance(stock.price().orElse(null), stock.security().currency());
        if (distance.isEmpty()) return;
        OpinionSummary.Advice advice = page.opinions().advice();
        String target = "das mittlere Kursziel liegt " + IdeaText.share(Math.abs(distance.getAsDouble())) + (distance.getAsDouble() > 0 ? " über" : " unter") + " dem Kurs";
        String text = advice == null || advice.text().isEmpty() ? "Analysten: " + target + "." : "Analysten: " + advice.text() + ", " + target + ".";
        if (distance.getAsDouble() >= 10 && (advice == null || advice.buy() * 2 >= advice.total())) idea.because(reason(text, "Analystenmeinungen", 8));
        else if (distance.getAsDouble() <= -5) idea.but(reason(text, "Analystenmeinungen", 5));
    }

    private static IdeaReason reason(String text, String basis, int points) {
        return new IdeaReason(ID, ReasonOrigin.COMPANY, text, basis, points);
    }
}
