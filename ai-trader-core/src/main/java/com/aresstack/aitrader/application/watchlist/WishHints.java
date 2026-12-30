package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition.Side;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Values whose price has come to the one their user waits for, and those where that may happen today. */
public final class WishHints implements WatchHints.Source {
    /** Near is what the price makes up on a usual day, but no less and no more than this; in percent. */
    private static final double LEAST = 1.5, MOST = 3;

    private final PersonalBook book;

    public WishHints(PersonalBook book) {
        this.book = book;
    }

    @Override public List<WatchHint> hints(Watched value) {
        return value.wish().filter(way -> way.percent() != null).flatMap(way -> hint(way, value)).stream().toList();
    }

    private static Optional<WatchHint> hint(WishWay way, Watched value) {
        BigDecimal last = value.last().orElseThrow();
        String now = price(last, value), wish = way.wish().text();
        return switch (way.reached()) {
            case TODAY -> says(value, WatchHint.ACT + 5, "Wunschkurs erreicht", switch (way.side()) {
                case BELOW -> "Der Kurs ist auf " + now + " gefallen und hat deinen Wunschkurs von " + wish + " erreicht.";
                case ABOVE -> "Der Kurs ist auf " + now + " gestiegen und hat deinen Wunschkurs von " + wish + " erreicht.";
                case REACHED -> "Der Kurs steht bei deinem Wunschkurs von " + wish + ".";
            });
            case TOUCHED -> says(value, WatchHint.TODAY + 13, "Wunschkurs erreicht", "Der Kurs war " + session(value) + " schon bei "
                    + price(WishWay.furthest(value.price(), way.side()).orElseThrow(), value) + " und hat deinen Wunschkurs von " + wish + " erreicht. "
                    + (value.today() ? "Jetzt steht er" : "Zuletzt stand er") + " bei " + now + ".");
            case EARLIER -> says(value, WatchHint.LOOK + 5, (way.side() == Side.BELOW ? "unter" : "über") + " Wunschkurs",
                    "Der Kurs steht bei " + now + beyond(last, way) + " deinem Wunschkurs von " + wish + ".");
            case NOT_YET -> near(way, value, wish);
        };
    }

    private static Optional<WatchHint> near(WishWay way, Watched value, String wish) {
        Double usual = value.figures() == null ? null : value.figures().move();
        // As it is read: what says "1,5 %" is no more than that.
        double left = Math.round(Math.abs(way.percent()) * 10) / 10.0;
        if (left > (usual == null ? LEAST : Math.clamp(usual, LEAST, MOST))) return Optional.empty();
        String percent = BriefingText.percent(left);
        return says(value, WatchHint.TODAY + (way.alarm() ? 12 : 8), "Wunschkurs nah, " + percent, "Bis zu deinem Wunschkurs von " + wish + " fehlen noch " + percent + "."
                + (usual != null && left <= usual ? " So weit bewegt sich der Kurs an einem üblichen Tag." : ""));
    }

    /** ", 3,6 % unter": by how much a price is beyond the wish. */
    private static String beyond(BigDecimal last, WishWay way) {
        double percent = Math.abs(last.doubleValue() / way.wish().price().doubleValue() - 1) * 100;
        String side = way.side() == Side.BELOW ? "unter" : "über";
        return percent < 0.05 ? " und damit an" : ", " + BriefingText.percent(percent) + " " + side;
    }

    private static String session(Watched value) {
        LocalDate today = value.now().toLocalDate();
        return BriefingText.session(value.session(), today);
    }

    private static String price(BigDecimal price, Watched value) {
        return AlertText.price(price, value.entry().listing().currency());
    }

    private static Optional<WatchHint> says(Watched value, int rank, String text, String detail) {
        return Optional.of(new WatchHint(rank, WatchHint.Symbol.WISH, text, detail,
                WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, value.instrument(), value.entry().listing())));
    }

    @Override public Subscription onChange(Runnable changed) {
        return book.onChange(changed);
    }
}
