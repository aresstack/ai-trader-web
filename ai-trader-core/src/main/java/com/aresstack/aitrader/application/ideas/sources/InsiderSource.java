package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Members of the board who buy shares of their own company with their own money. Sales say little, because they have
 * many reasons; only several sellers without a single buyer are worth a word.
 */
public final class InsiderSource extends PageSource {
    public static final String ID = "insider";
    private static final int DAYS = 60;
    private static final double LARGE = 500_000;
    private static final int MANY_SELLERS = 4;

    /** Purchases or sales of one kind, added up. */
    private static final class Sum {
        private final Set<String> people = new HashSet<>();
        private double value;
        private String currency = "";
        private InsiderTransaction latest;

        void add(InsiderTransaction trade) {
            people.add(trade.personKey());
            if (latest == null || trade.transactionDate().isAfter(latest.transactionDate())) latest = trade;
            if (trade.value() == null) return;
            if (currency.isEmpty()) currency = trade.currency();
            if (currency.equals(trade.currency())) value += trade.value().doubleValue();
        }

        String amount() {
            return value <= 0 ? "" : " für zusammen " + IdeaText.amount(value, currency);
        }
    }

    public InsiderSource(CompanyPages pages) {
        super(pages);
    }

    @Override public String id() {
        return ID;
    }

    @Override public String name() {
        return "Insiderkäufe";
    }

    @Override public String description() {
        return "Vorstände und Aufsichtsräte, die in den letzten zwei Monaten Aktien der eigenen Firma gekauft haben, laut Pflichtmeldung.";
    }

    @Override void read(StockBriefing page, IdeaStock stock, LocalDate today, Candidate.Builder idea) {
        List<InsiderRecord> records = page.facts().list(BriefingFacts.INSIDERS);
        Sum bought = new Sum(), sold = new Sum();
        for (InsiderRecord record : records) {
            InsiderTransaction trade = record.current();
            if (trade.derivative() || trade.transactionDate() == null || trade.transactionDate().isBefore(today.minusDays(DAYS)) || trade.transactionDate().isAfter(today)) continue;
            if (trade.type() == InsiderTransactionType.PURCHASE) bought.add(trade);
            else if (trade.type() == InsiderTransactionType.SALE) sold.add(trade);
        }
        int buyers = bought.people.size(), sellers = sold.people.size();
        if (buyers > 0) {
            int points = (buyers >= 3 ? 20 : buyers == 2 ? 16 : 11) + (bought.value >= LARGE ? 4 : 0);
            idea.because(new IdeaReason(ID, ReasonOrigin.COMPANY, (buyers == 1 ? "Ein Mitglied der Führung hat" : buyers + " Mitglieder der Führung haben")
                    + " eigene Aktien" + bought.amount() + " gekauft, zuletzt am " + IdeaText.day(bought.latest.transactionDate(), today) + ".",
                    "Pflichtmeldungen zu Insidergeschäften", points, bought.latest.sourceUrl()));
        } else if (sellers >= MANY_SELLERS) {
            idea.but(new IdeaReason(ID, ReasonOrigin.COMPANY, sellers + " Mitglieder der Führung haben eigene Aktien" + sold.amount() + " verkauft, niemand hat gekauft.",
                    "Pflichtmeldungen zu Insidergeschäften, letzte zwei Monate", 3, sold.latest.sourceUrl()));
        }
    }
}
