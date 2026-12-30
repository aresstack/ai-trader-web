package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.CompanyFacts;
import com.aresstack.aitrader.application.insider.InsiderDeal;
import com.aresstack.aitrader.application.insider.InsiderRow;
import com.aresstack.aitrader.application.insider.InsiderWords;
import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** What stands behind one deal: what it means, everything the report says about it and what else this person has done. */
final class InsiderDetails extends VBox {
    private static final double BESIDE = 760;
    private static final int MOST_OTHERS = 5;

    private final Consumer<InsiderRow> wished;
    private final Label meaning = Bits.wrapped("");
    private final Pairs facts = new Pairs();
    private final HBox report = Bits.line(5, Icons.of(Icons.WEB, 14), Bits.text("Meldung im Original", "small"));
    private final Label othersTitle = Bits.wrapped("", "part-title");
    private final VBox deals = new VBox(1), others = new VBox(4, othersTitle, deals);
    private String url = "";

    /** @param wished told when the user wants to see another deal of this person */
    InsiderDetails(Consumer<InsiderRow> wished) {
        this.wished = wished;
        getStyleClass().add("insider-details");
        Bits.click(report, () -> MarketIntelUi.browse(url));
        getChildren().add(new Beside(BESIDE, 0.6, 26, new VBox(10, meaning, facts), others));
    }

    /**
     * @param others what else is known of this person, the newest first
     * @param listed those of them that stand in the list, so that a click can lead to them
     */
    void show(InsiderRow row, List<InsiderRow> others, List<InsiderRow> listed, LocalDate today) {
        InsiderTransaction line = row.deal().line();
        meaning.setText(InsiderWords.meaning(line));
        url = line.sourceUrl();
        boolean linked = url.startsWith("http");
        if (linked) Bits.tip(report, url);
        facts.show(facts(row, today), linked ? new Node[]{report} : new Node[0]);
        Bits.show(this.others, !others.isEmpty());
        othersTitle.setText("Weitere Geschäfte von " + InsiderWords.person(line.person()));
        deals.getChildren().setAll(others.stream().limit(MOST_OTHERS).map(other -> other(other, listed.stream().anyMatch(there -> there.deal().id().equals(other.deal().id())))).toList());
    }

    static List<CompanyFacts.Fact> facts(InsiderRow row, LocalDate today) {
        InsiderDeal deal = row.deal();
        InsiderTransaction line = deal.line();
        List<CompanyFacts.Fact> facts = new ArrayList<>();
        facts.add(new CompanyFacts.Fact("Person", InsiderWords.person(line.person()), ""));
        String function = InsiderWords.function(line.role());
        if (!function.isEmpty()) facts.add(new CompanyFacts.Fact("Funktion", function + (function.equalsIgnoreCase(line.role()) ? "" : " (" + line.role() + ")"), ""));
        String amount = InsiderLine.amount(deal), parts = parts(deal);
        if (!amount.isEmpty()) facts.add(new CompanyFacts.Fact("Umfang", amount + parts, ""));
        String reported = BriefingText.day(deal.reported(), today);
        if (deal.type() == InsiderTransactionType.PLANNED_SALE) {
            facts.add(new CompanyFacts.Fact("Angekündigt", reported, "Wer seine Aktien verkaufen will, muss das der US-Börsenaufsicht oft vorher sagen. Die Ankündigung gilt 90 Tage."));
            if (deal.day().isAfter(deal.reported())) facts.add(new CompanyFacts.Fact("Geplant für", BriefingText.day(deal.day(), today), ""));
        } else {
            facts.add(new CompanyFacts.Fact("Gehandelt", BriefingText.day(deal.day(), today), ""));
            facts.add(new CompanyFacts.Fact("Gemeldet", reported + later(deal), "In den USA müssen Insider ihre Geschäfte in der Regel innerhalb von zwei Handelstagen melden."));
        }
        if (deal.after() != null) facts.add(new CompanyFacts.Fact("Besitzt danach", after(deal), "So viele nennt die Meldung. Weitere können der Familie oder einer Stiftung gehören."));
        if (row.since() != null) facts.add(new CompanyFacts.Fact("Kurs seitdem", BriefingText.signed(row.since()), "Vom Schlusskurs dieses Tages bis heute."));
        InsiderRecord record = deal.parts().getFirst();
        if (line.correction() || record.version() > 1) {
            facts.add(new CompanyFacts.Fact("Berichtigt", "Diese Meldung ersetzt eine frühere" + (line.correctsFiledOn() == null ? "" : " vom " + BriefingText.day(line.correctsFiledOn(), today)), ""));
        }
        return facts;
    }

    /** A large order is carried out in many parts at different prices. */
    private static String parts(InsiderDeal deal) {
        if (deal.parts().size() < 2) return "";
        List<BigDecimal> prices = deal.parts().stream().map(part -> part.current().price()).filter(Objects::nonNull).sorted(Comparator.naturalOrder()).toList();
        String currency = deal.line().currency();
        boolean span = prices.size() == deal.parts().size() && prices.getFirst().compareTo(prices.getLast()) != 0;
        return ", in " + deal.parts().size() + " Teilen" + (span ? " zu " + BriefingText.price(prices.getFirst(), "") + " bis " + BriefingText.price(prices.getLast(), currency) : "");
    }

    private static String later(InsiderDeal deal) {
        long days = ChronoUnit.DAYS.between(deal.day(), deal.reported());
        return days == 1 ? ", einen Tag später" : days > 1 ? ", " + days + " Tage später" : "";
    }

    private static String after(InsiderDeal deal) {
        String unit = deal.line().derivative() ? " Optionen" : " Aktien";
        if (deal.after().signum() == 0) return "keine" + unit + " mehr";
        return InsiderLine.count(deal.after()) + unit + deal.change().stream().mapToObj(percent -> Math.abs(percent) < 0.05 ? ", fast so viele wie vorher"
                : ", " + BriefingText.percent(Math.abs(percent)) + (percent > 0 ? " mehr" : " weniger") + " als vorher").findFirst().orElse("");
    }

    private Node other(InsiderRow row, boolean listed) {
        InsiderDeal deal = row.deal();
        HBox line = Bits.line(7, new DealSign(deal), Bits.whole(BriefingText.shortDay(deal.day()), "small"), Bits.wide(Bits.text(InsiderWords.kind(deal.line()))),
                Bits.whole(InsiderLine.sum(deal.value(), deal.line().currency()), "small"));
        line.getStyleClass().add("other-call");
        String amount = InsiderLine.amount(deal);
        Bits.tip(line, amount);
        return listed ? Bits.click(line, () -> wished.accept(row)) : line;
    }
}
