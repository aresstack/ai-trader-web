package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaMarkets;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.MarketDays;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the wider picture says about a share somebody else found: its long trend, whether it has run hot, an old high
 * in the way, and whether the whole market is falling. Mostly objections; it never proposes anything itself.
 */
final class ChartPicture implements IdeaSource {
    static final String ID = "trend";
    private static final String MARKET = "Der ganze Markt ", OLD_HIGH = "Vom Jahreshoch ";
    private final IdeaMarkets markets;

    ChartPicture(IdeaMarkets markets) {
        this.markets = markets;
    }

    @Override public String id() {
        return ID;
    }

    @Override public String name() {
        return "Großes Bild";
    }

    @Override public String description() {
        return "Prüft den langfristigen Trend der Aktie und des ganzen Marktes und nennt, was im Weg steht.";
    }

    @Override public Stage stage() {
        return Stage.NARROW;
    }

    @Override public Search begin(IdeaRun run) {
        return new Search() {
            private final List<Candidate> found = new ArrayList<>();
            private final Map<String, Optional<IdeaReason>> moods = new HashMap<>();

            @Override public void look(IdeaStock stock) {
                Course course = Course.of(stock);
                if (course.size() < 60) return;
                LocalDate today = MarketDays.today(stock.security().market(), run.now());
                Candidate.Builder rising = Candidate.support(ID, stock.security(), IdeaDirection.RISING);
                picture(course, stock.security(), rising, today);
                moods.computeIfAbsent(stock.security().market(), market -> mood(market, run)).ifPresent(rising::but);
                found.add(rising.build());
            }

            @Override public List<Candidate> finish() {
                return found.stream().filter(one -> !one.reasons().isEmpty() || !one.objections().isEmpty()).toList();
            }
        };
    }

    /** Whether a statement is about more than the trend and the last movements of the share itself. */
    static boolean beyond(IdeaReason reason) {
        return reason.text().startsWith(MARKET) || reason.text().startsWith(OLD_HIGH);
    }

    static void picture(Course course, IdeaSecurity security, Candidate.Builder idea, LocalDate today) {
        int last = course.last();
        String currency = security.currency();
        String basis = "Tageskurse bis " + IdeaText.day(course.day(last), today);
        double price = course.close[last];
        if (course.uptrend(last)) {
            idea.because(new IdeaReason(ID, ReasonOrigin.CHART, "Langfristig geht es aufwärts: Der Kurs steht über seinem steigenden 200-Tage-Schnitt von "
                    + IdeaText.price(course.sma200[last], currency) + ".", basis, 8));
        } else if (course.downtrend(last)) {
            idea.but(new IdeaReason(ID, ReasonOrigin.CHART, "Langfristig geht es abwärts: Der Kurs steht unter seinem fallenden 200-Tage-Schnitt von "
                    + IdeaText.price(course.sma200[last], currency) + ".", basis, 10));
        }
        if (course.rsi[last] >= 72) {
            idea.but(new IdeaReason(ID, ReasonOrigin.CHART, "Die Aktie ist schon heiß gelaufen, oft folgt darauf eine Pause.",
                    basis + ", RSI " + IdeaText.number(course.rsi[last], 0), 7));
        }
        double stretch = Double.isNaN(course.sma50[last]) ? 0 : (price - course.sma50[last]) / course.atr[last];
        if (stretch >= 4) {
            idea.but(new IdeaReason(ID, ReasonOrigin.CHART, "Der Kurs ist weit über seinem Schnitt der letzten 50 Tage von "
                    + IdeaText.price(course.sma50[last], currency) + ".", basis, 5));
        }
        double month = course.change(last, 21);
        if (month <= -20) {
            idea.but(new IdeaReason(ID, ReasonOrigin.CHART, "Die Aktie hat in vier Wochen " + IdeaText.share(-month) + " verloren, der Verkaufsdruck kann anhalten.", basis, 7));
        }
        double year = last >= 250 ? course.high[course.highest(last - 249, last)] : Double.NaN;
        if (year > 0 && price < year * 0.6) {
            idea.but(new IdeaReason(ID, ReasonOrigin.CHART, OLD_HIGH + "bei " + IdeaText.price(year, currency) + " fehlen "
                    + IdeaText.share((1 - price / year) * 100) + ", viele Käufer von damals warten auf einen Ausstieg.", basis, 6));
        }
    }

    /** Whether the whole market speaks against buying; empty when it does not or its index is not known. */
    private Optional<IdeaReason> mood(String market, IdeaRun run) {
        List<DailyBar> bars = new ArrayList<>(markets.index(market));
        while (!bars.isEmpty() && !MarketDays.finished(market, bars.getLast().session(), run.now())) bars.removeLast();
        if (bars.size() < Course.LONG + Course.TREND) return Optional.empty();
        Course index = Course.of(bars);
        int last = index.last();
        String name = markets.indexName(market).isEmpty() ? "Gesamtmarkt" : markets.indexName(market);
        String basis = name + ", Tageskurse bis " + IdeaText.day(index.day(last), MarketDays.today(market, run.now()));
        if (index.downtrend(last)) {
            return Optional.of(new IdeaReason(ID, ReasonOrigin.CHART, MARKET + "fällt: Der " + name + " steht unter seinem fallenden 200-Tage-Schnitt.", basis, 8));
        }
        double fortnight = index.change(last, 10);
        if (fortnight <= -5) {
            return Optional.of(new IdeaReason(ID, ReasonOrigin.CHART, MARKET + "ist unter Druck: Der " + name + " hat in zwei Wochen "
                    + IdeaText.share(-fortnight) + " verloren.", basis, 6));
        }
        return Optional.empty();
    }
}
