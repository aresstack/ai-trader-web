package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.OpinionSummary;
import com.aresstack.aitrader.application.briefing.PageCurrency;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;

/** What analysts expect and what the company's own people do with their shares. */
final class OpinionsCard extends Card {
    private final ShareBar advice = new ShareBar();
    private final Label buy = Bits.whole("", "small"), hold = Bits.whole("", "small"), sell = Bits.whole("", "small");
    private final VBox advised = new VBox(4, advice, Bits.line(4, buy, Bits.space(), hold, Bits.space(), sell));
    private final Label expected = Bits.wrapped("", "second");
    private final SpanBar targets = new SpanBar();
    private final VBox targeted = new VBox(6, expected, targets);
    private final Label latest = Bits.wrapped("");
    private final HBox call = Bits.line(6, Bits.symbol(Icons.ANALYST), Bits.wide(latest));
    private final Label trades = Bits.wrapped("");
    private final HBox insiders = Bits.click(Bits.line(6, Bits.symbol(Icons.BRIEFCASE), Bits.wide(trades)), () -> page().open(PanelKind.INSIDER_TRADES));

    OpinionsCard(PageActions page) {
        super(BriefingCard.OPINIONS, page);
        advice.setMaxWidth(Double.MAX_VALUE);
        content(advised, targeted, call, insiders);
        details(PanelKind.ANALYSTS, "Alle Analysten");
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[]{BriefingFacts.ANALYSTS, BriefingFacts.INSIDERS};
    }

    @Override double usualHeight() {
        return 235;
    }

    @Override Answer fill(StockBriefing briefing) {
        OpinionSummary opinions = briefing.opinions();
        OpinionSummary.Advice said = opinions.advice();
        boolean counted = said != null && said.total() > 0;
        show(advised, counted);
        if (counted) {
            advice.show(List.of(new ShareBar.Piece(said.buy(), "buy", said.buy() + " raten zum Kauf"),
                    new ShareBar.Piece(said.hold(), "hold", said.hold() + " raten zum Halten"), new ShareBar.Piece(said.sell(), "sell", said.sell() + " raten zum Verkauf")));
            buy.setText(said.buy() + " Kaufen");
            hold.setText(said.hold() + " Halten");
            sell.setText(said.sell() + " Verkaufen");
        }
        PageCurrency money = page().currency();
        OpinionSummary.Targets aims = money.shown(opinions.targets());
        show(targeted, aims != null);
        if (aims != null) show(aims, opinions.targets(), money);
        OpinionSummary.Call newest = opinions.latest();
        show(call, newest != null);
        if (newest != null) {
            latest.setText(newest.text());
            Bits.tip(latest, "Die neueste Einschätzung" + (newest.date() == null ? "" : ", " + BriefingText.day(newest.date(), briefing.today())));
        }
        boolean traded = opinions.insiders() != null;
        show(insiders, traded);
        if (traded) {
            trades.setText(opinions.insiders().text());
            Bits.tip(insiders, "Vorstände und große Eigentümer müssen melden, wenn sie eigene Aktien kaufen oder verkaufen.\nKäufe sagen mehr als Verkäufe: "
                    + "Verkauft wird aus vielen Gründen, gekauft meist nur aus einem.");
        }
        if (!counted && aims == null && newest == null) {
            if (!traded) return Answer.none("Keine Einschätzungen bekannt", briefing.facts().fact(BriefingFacts.ANALYSTS).problem());
            return Answer.of("Keine Analysten bekannt", briefing.facts().fact(BriefingFacts.ANALYSTS).problem());
        }
        OptionalDouble distance = aims == null ? OptionalDouble.empty() : aims.distance(money.price(), money.currency());
        String answer = counted ? said.text() : distance.isPresent() ? "Kursziel " + way(distance.getAsDouble()) : newest != null ? "Eine Einschätzung bekannt" : "Kursziele bekannt";
        return Answer.of(answer, "Analysten von Banken beurteilen die Firma. Sie irren sich oft, die Richtung vieler zusammen sagt mehr als ein einzelner.");
    }

    private static String way(double percent) {
        return Math.abs(percent) < 1 ? "liegt beim heutigen Kurs" : BriefingText.percent(Math.abs(percent)) + (percent > 0 ? " über dem Kurs" : " unter dem Kurs");
    }

    /** @param named the targets as the analysts wrote them, perhaps in another currency */
    private void show(OpinionSummary.Targets aims, OpinionSummary.Targets named, PageCurrency money) {
        BigDecimal price = money.price();
        OptionalDouble distance = aims.distance(price, money.currency());
        String currency = aims.currency().isBlank() ? money.currency() : aims.currency();
        expected.setText("Kursziel im Schnitt " + BriefingText.price(aims.average(), currency) + (distance.isEmpty() ? "" : ", " + way(distance.getAsDouble())));
        List<SpanBar.Mark> marks = new ArrayList<>();
        // In another currency today's price has no place on this scale.
        if (price != null && distance.isPresent()) marks.add(new SpanBar.Mark(price.doubleValue(), "Kurs", true, "price"));
        boolean span = aims.low().compareTo(aims.high()) != 0;
        if (span) {
            marks.add(new SpanBar.Mark(aims.low().doubleValue(), BriefingText.price(aims.low(), currency), false, "end"));
            marks.add(new SpanBar.Mark(aims.high().doubleValue(), BriefingText.price(aims.high(), currency), false, "end"));
        }
        marks.add(new SpanBar.Mark(aims.average().doubleValue(), span ? "" : BriefingText.price(aims.average(), currency), false, "average"));
        targets.show(aims.low().doubleValue(), aims.high().doubleValue(), marks);
        Bits.tip(targets, "Niedrigstes Kursziel " + BriefingText.price(aims.low(), currency) + ", höchstes " + BriefingText.price(aims.high(), currency)
                + ", im Schnitt " + BriefingText.price(aims.average(), currency) + "."
                + (aims == named ? "" : "\nUmgerechnet zum heutigen Wechselkurs, im Original " + BriefingText.price(named.average(), named.currency()) + "."));
    }
}
