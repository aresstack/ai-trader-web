package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.trading.strategy.SellRules;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;
import com.aresstack.aitrader.domain.trading.strategy.TypicalTrade;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Puts what the program knows about a share into sentences a plan can start with: how its price stands, the buy
 * signals of the strategies, why it has fallen, a trade idea of the day and the latest reports. They are offered,
 * never entered on their own; the user decides what they believe.
 */
public final class PlanIdeas {
    private static final int QUARTER = 60;
    private static final int YEAR = 250;
    private static final int LONG_AVERAGE = 200;
    private static final int SHORT_AVERAGE = 50;
    private static final int MOST_SIGNALS = 3;
    private static final int MOST_REPORTS = 4;
    /** A fall smaller than this is an ordinary day or two. */
    private static final double PULLBACK = 0.04;
    private static final double CRASH = 0.15;

    private PlanIdeas() {
    }

    /** What the price itself says: facts, each with the hope that goes with it. Empty with less than three months of prices. */
    public static List<PlanIdea> course(PlanBasis basis) {
        List<Candle> days = basis.days();
        if (days.size() < QUARTER || basis.price() == null) return List.of();
        double price = basis.price().doubleValue(), range = PlanMarks.of(days, basis.zone(), 20).usualDay();
        int high = extreme(days, QUARTER, true), low = extreme(days, QUARTER, false);
        double top = days.get(high).high().doubleValue(), bottom = days.get(low).low().doubleValue(), below = 1 - price / top;
        double slow = average(days, LONG_AVERAGE), quick = average(days, SHORT_AVERAGE);
        boolean rising = slow > 0 && price > slow;
        List<String> said = new ArrayList<>();
        if (below >= PULLBACK && rising) {
            said.add("Rücksetzer im Aufwärtstrend: " + percent(below) + " unter dem Hoch vom " + day(basis, high) + ", aber weiter über dem Schnitt der letzten 200 Tage.");
        } else if (below >= CRASH) {
            said.add("Stark gefallen: " + percent(below) + " unter dem Hoch vom " + day(basis, high) + ". Ich setze auf eine Erholung.");
        }
        int year = extreme(days, Math.min(YEAR, days.size()), true);
        if (days.size() >= YEAR && price >= days.get(year).high().doubleValue() * 0.99) {
            said.add("So hoch wie seit einem Jahr nicht. Ich setze darauf, dass die Stärke anhält.");
        } else if (rising && quick > slow && price > quick) {
            said.add("Stabiler Aufwärtstrend: Der Kurs steht über dem Schnitt der letzten 50 und der letzten 200 Tage.");
        }
        if (price - bottom <= 1.5 * range && price > bottom) {
            said.add("Nahe am Tief vom " + day(basis, low) + ": Dort haben zuletzt wieder Käufer zugegriffen.");
        } else if (turned(days, low)) {
            said.add("Dreht nach oben: Nach dem Tief vom " + day(basis, low) + " hat die Aktie zum ersten Mal wieder über dem Hoch des Vortags geschlossen.");
        }
        if (said.isEmpty()) {
            boolean half = price < (top + bottom) / 2;
            said.add("Seitwärts seit drei Monaten: Der Kurs steht in der " + (half ? "unteren" : "oberen") + " Hälfte der Spanne. Ich setze auf "
                    + (half ? "den Weg zurück zum oberen Rand." : "einen Ausbruch nach oben."));
        }
        return said.stream().map(text -> PlanIdea.of(PlanIdea.Kind.COURSE, text, "", null)).toList();
    }

    /** The strategies whose last finished day gave a buy signal and that have proven themselves at this share, the best first. */
    public static List<PlanIdea> signals(StrategyReview review, List<Candle> days, StrategyAnalysis strategies) {
        return review.convincing().stream().limit(MOST_SIGNALS).map(trial -> strategy(trial, days, strategies)).toList();
    }

    /**
     * A plan that follows a strategy: with what sells again, and with stop, target and holding time the way purchases of
     * this strategy usually went at this share.
     *
     * @param days the finished days it was checked on
     */
    public static PlanIdea strategy(StrategyTrial trial, List<Candle> days, StrategyAnalysis strategies) {
        return strategy(trial, days, strategies, SellRules.OWN);
    }

    /** @param rules how the user wants to sell what the strategy buys; what they leave open goes by the strategy */
    public static PlanIdea strategy(StrategyTrial trial, List<Candle> days, StrategyAnalysis strategies, SellRules rules) {
        String text = trial.strategy().name() + ": " + lower(trial.strategy().summary());
        Instant since = trial.state() == StrategyTrial.State.BUY ? trial.since() : null;
        return new PlanIdea(PlanIdea.Kind.STRATEGY, text, "Strategie", since, null, trial.spec(), rules.ownWay() ? strategies.exitFor(trial.spec()).stream().toList() : List.of(),
                TypicalTrade.of(trial, days).orElse(null), 0, rules);
    }

    /** Why it has fallen, as far as that was found out; empty for a rise and for a dividend. */
    public static List<PlanIdea> pullback(Pullback fall) {
        if (fall.noLoss() || fall.drop().percent() > -100 * PULLBACK) return List.of();
        String text = "Rücksetzer: " + percent(-fall.drop().percent() / 100) + " " + fall.span().phrase();
        if (fall.finding().state() == CauseFinding.State.FOUND) text += ". Grund: " + sentence(fall.finding().brief());
        else text += ", ohne dass ein Grund zu finden ist.";
        return List.of(PlanIdea.of(PlanIdea.Kind.PULLBACK, text, "", null));
    }

    /**
     * The open ideas of the day about this share that expect it to rise. Their prices are those of the home market; the
     * plan gets them in its own currency, or none at all while no exchange rate is known.
     */
    public static List<PlanIdea> ideas(List<IdeaEntry> board, PlanBasis basis, CurrencyRates rates) {
        Instrument share = basis.share();
        List<PlanIdea> found = new ArrayList<>();
        for (IdeaEntry entry : board) {
            TradeIdea idea = entry.idea();
            if (!entry.open() || entry.hidden() || idea.levels().direction() != IdeaDirection.RISING || !about(idea.security(), share)) continue;
            found.add(new PlanIdea(PlanIdea.Kind.TRADE_IDEA, sentence(idea.summary()), "Handelsidee", idea.createdAt(),
                    prices(idea.levels(), idea.security().currency(), basis, rates).orElse(null)));
        }
        return found;
    }

    private static Optional<PlanIdea.Prices> prices(PriceLevels levels, String currency, PlanBasis basis, CurrencyRates rates) {
        String wanted = basis.currency();
        // The points of an index have no currency, and nothing to convert.
        if (wanted.isEmpty() || currency.equalsIgnoreCase(wanted)) return Optional.of(new PlanIdea.Prices(levels.entry(), levels.stop(), levels.target(), wanted));
        if (currency.isBlank()) return Optional.empty();
        return rates.rate(currency, wanted).map(rate -> new PlanIdea.Prices(converted(levels.entry(), rate), converted(levels.stop(), rate),
                converted(levels.target(), rate), wanted));
    }

    private static BigDecimal converted(BigDecimal price, ExchangeRate rate) {
        return PlanMarks.price(rate.convert(price).doubleValue());
    }

    private static boolean about(IdeaSecurity security, Instrument share) {
        return !security.isin().isEmpty() ? security.isin().equalsIgnoreCase(share.isin()) : security.instrumentId().equals(share.id());
    }

    /** The newest reports about the share. */
    public static List<PlanIdea> news(List<NewsHeadline> headlines) {
        return headlines.stream().filter(report -> !report.headline().isBlank()).sorted(Comparator.comparing(NewsHeadline::time, Comparator.nullsFirst(Comparator.naturalOrder())).reversed())
                .limit(MOST_REPORTS).map(report -> PlanIdea.of(PlanIdea.Kind.NEWS, report.headline().strip(), report.source(), report.time())).toList();
    }

    // ---- reading the course ----

    private static int extreme(List<Candle> days, int span, boolean high) {
        int found = days.size() - span;
        for (int i = found + 1; i < days.size(); i++) {
            int compared = high ? days.get(i).high().compareTo(days.get(found).high()) : days.get(found).low().compareTo(days.get(i).low());
            if (compared >= 0) found = i;
        }
        return found;
    }

    private static double average(List<Candle> days, int span) {
        if (days.size() < span) return 0;
        double sum = 0;
        for (Candle day : days.subList(days.size() - span, days.size())) sum += day.close().doubleValue();
        return sum / span;
    }

    /** The first close above the high of the day before since a low of the last two weeks, and it was yesterday. */
    private static boolean turned(List<Candle> days, int low) {
        int last = days.size() - 1;
        if (last - low < 1 || last - low > 10 || days.get(last).close().compareTo(days.get(last - 1).high()) <= 0) return false;
        for (int i = low + 1; i < last; i++) if (days.get(i).close().compareTo(days.get(i - 1).high()) > 0) return false;
        return true;
    }

    // ---- words ----

    private static String day(PlanBasis basis, int index) {
        LocalDate day = LocalDate.ofInstant(basis.days().get(index).time(), basis.zone());
        return DateTimeFormatter.ofPattern(day.getYear() == basis.today().getYear() ? "d. MMMM" : "d. MMMM yyyy", Locale.GERMANY).format(day);
    }

    private static String percent(double part) {
        double size = Math.abs(part) * 100;
        return new DecimalFormat(size < 9.95 ? "0.#" : "0", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(size) + " %";
    }

    private static String lower(String sentence) {
        return sentence.isEmpty() ? "" : Character.toLowerCase(sentence.charAt(0)) + sentence.substring(1);
    }

    private static String sentence(String text) {
        String clean = text.strip();
        return clean.isEmpty() || ".!?…".indexOf(clean.charAt(clean.length() - 1)) >= 0 ? clean : clean + ".";
    }

    /** How long ago something was, for a list: "heute", "gestern", "vor 3 Tagen". */
    public static String ago(Instant at, PlanBasis basis) {
        if (at == null) return "";
        long days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.ofInstant(at, basis.zone()), basis.today());
        return days <= 0 ? "heute" : days == 1 ? "gestern" : "vor " + days + " Tagen";
    }
}
