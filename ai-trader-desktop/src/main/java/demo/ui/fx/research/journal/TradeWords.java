package demo.ui.fx.research.journal;

import com.aresstack.aitrader.domain.journal.JournalExecution;
import com.aresstack.aitrader.domain.journal.JournalText;
import com.aresstack.aitrader.domain.journal.JournalTrade;

import java.math.BigDecimal;
import java.time.Instant;

/** A trade told in whole sentences, for the window and for the advisors. */
final class TradeWords {
    private TradeWords() {
    }

    static String story(JournalTrade trade, Instant now) {
        StringBuilder text = new StringBuilder();
        long purchases = trade.executions().stream().filter(JournalExecution::purchase).count(), sales = trade.executions().size() - purchases;
        text.append("Gekauft am ").append(JournalUi.moment(trade.opened(), trade.first().timeKnown()));
        if (purchases > 1) text.append(" und ").append(purchases == 2 ? "noch einmal" : purchases - 1 + "-mal").append(" danach");
        text.append(": ").append(JournalUi.pieces(trade.bought())).append(" Stück zu ").append(purchases > 1 ? "durchschnittlich " : "")
                .append(JournalUi.price(trade.entry(), trade.first().currency())).append(".");
        if (sales > 0) {
            JournalExecution last = trade.last().purchase() ? trade.executions().stream().filter(one -> !one.purchase()).reduce((one, other) -> other).orElseThrow() : trade.last();
            text.append(trade.closed() ? " " + last.kind().label() + " am " : " Ein Teil verkauft, zuletzt am ").append(JournalUi.moment(last.time(), last.timeKnown()))
                    .append(sales > 1 ? " zu durchschnittlich " : " zu ").append(JournalUi.price(trade.exit(), last.currency())).append(".");
        }
        text.append(trade.closed() ? " Gehalten: " : " Läuft seit: ").append(JournalText.span(trade.held(now))).append(".");
        BigDecimal fees = trade.fees();
        if (!trade.feesKnown()) text.append(fees.signum() > 0 ? " Gebühren sind nur zum Teil bekannt: " + JournalText.euros(fees) + "." : " Gebühren sind nicht bekannt.");
        else text.append(" Gebühren: ").append(JournalText.euros(fees)).append(".");
        return text.toString();
    }

    /** What became of the plan; empty without one. */
    static String plan(JournalTrade trade) {
        if (trade.stop() == null) return trade.closed() ? "Ohne Stopp gekauft." : "Dieses Geschäft hat noch keinen Stopp.";
        String stop = "Stopp bei " + JournalUi.price(trade.stop(), trade.first().currency())
                + (trade.note().target() == null ? "" : ", Ziel bei " + JournalUi.price(trade.note().target(), trade.first().currency()));
        String risk = trade.perRisk() == null ? "" : " Du hast " + JournalText.euros(trade.risk()) + " riskiert und "
                + (trade.result().signum() >= 0 ? JournalText.euros(trade.result()) + " gewonnen." : JournalText.euros(trade.result().abs()) + " verloren.");
        if (!trade.closed()) return stop + ".";
        return stop + switch (trade.stopOutcome()) {
            case KEPT -> ", er hat den Verlust begrenzt.";
            case BROKEN -> ", verkauft hast du erst darunter.";
            default -> trade.last().kind() == JournalExecution.Kind.TARGET ? ", das Ziel wurde erreicht." : ", er wurde nicht gebraucht.";
        } + risk;
    }
}
