package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.research.etf.EtfMasterFacts;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** What a fund holds and what it costs. */
final class FundCard extends Card {
    private final FactRows rows = new FactRows();
    private EtfMasterFacts shown;

    FundCard(PageActions page) {
        super(BriefingCard.FUND, page);
        content(rows);
        details(PanelKind.ETF_SCREENER, "Andere Fonds auf denselben Index");
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[]{BriefingFacts.FUND};
    }

    @Override double usualHeight() {
        return 200;
    }

    @Override Answer fill(StockBriefing briefing) {
        EtfMasterFacts facts = briefing.facts().value(BriefingFacts.FUND).orElse(null);
        if (facts == null || !facts.informative()) return Answer.none("Zu diesem Fonds sind keine Angaben bekannt", briefing.facts().fact(BriefingFacts.FUND).problem());
        if (!facts.equals(shown)) {
            shown = facts;
            rows.show(rows(facts));
        }
        BigDecimal cost = facts.ongoingCharges();
        if (cost == null) return Answer.of(facts.benchmark().isEmpty() ? "" : "Folgt dem " + facts.benchmark());
        String verdict = cost.doubleValue() <= 0.25 ? "Günstig: " : cost.doubleValue() >= 0.8 ? "Teuer: " : "";
        return Answer.of(verdict + (verdict.isEmpty() ? "Kostet " : "kostet ") + BriefingText.number(cost, 2) + " % im Jahr",
                "Die laufenden Kosten zieht der Fonds selbst ab, du bekommst dafür keine Rechnung. Viele Fonds auf große Indizes kosten unter 0,25 %.");
    }

    static List<FactRows.Row> rows(EtfMasterFacts facts) {
        List<FactRows.Row> rows = new ArrayList<>();
        if (!facts.benchmark().isEmpty()) rows.add(new FactRows.Row("Inhalt", facts.benchmark(), "Diesem Index folgt der Fonds: Er hält dieselben Werte im selben Verhältnis."));
        if (facts.ongoingCharges() != null) {
            BigDecimal each = facts.ongoingCharges().movePointRight(1);
            rows.add(new FactRows.Row("Kosten", BriefingText.number(facts.ongoingCharges(), 2) + " % im Jahr, " + BriefingText.price(each, "EUR") + " je 1.000 €",
                    "Laufende Kosten, die der Fonds aus seinem Vermögen nimmt."));
        }
        if (facts.distribution() != EtfProduct.Distribution.UNKNOWN) {
            boolean pays = facts.distribution() == EtfProduct.Distribution.DISTRIBUTING;
            rows.add(new FactRows.Row("Erträge", pays ? "werden ausgezahlt" : "bleiben im Fonds", pays ? "Dividenden kommen auf dein Konto. Das nennt man ausschüttend."
                    : "Dividenden werden gleich wieder angelegt. Das nennt man thesaurierend."));
        }
        if (facts.fundVolume() != null) {
            rows.add(new FactRows.Row("Größe", BriefingText.money(facts.fundVolume().amount(), facts.fundVolume().currency()),
                    "So viel Geld steckt im Fonds. Sehr kleine Fonds werden eher geschlossen, ab etwa 100 Mio. ist das unwahrscheinlich."));
        }
        if (facts.replication() != EtfProduct.Replication.UNKNOWN) {
            boolean swap = facts.replication() == EtfProduct.Replication.SYNTHETIC;
            rows.add(new FactRows.Row("Nachbildung", swap ? "über ein Tauschgeschäft" : "kauft die Werte selbst", swap ? "Der Fonds hält andere Werte und tauscht deren Ergebnis mit einer Bank."
                    : "Der Fonds besitzt die Aktien wirklich."));
        }
        if (!facts.provider().isEmpty()) rows.add(new FactRows.Row("Anbieter", facts.provider(), "Die Gesellschaft, die den Fonds führt."));
        if (!facts.fundCurrency().isEmpty()) rows.add(new FactRows.Row("Währung", facts.fundCurrency(), "In dieser Währung rechnet der Fonds."));
        return rows;
    }
}
