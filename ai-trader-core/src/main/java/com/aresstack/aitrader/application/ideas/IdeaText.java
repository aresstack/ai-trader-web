package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.TrackRecord;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Currency;
import java.util.Locale;

/** Puts ideas into the words and figures the window, the start page and the advisors all use. */
public final class IdeaText {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);
    private static final DateTimeFormatter DAY_YEAR = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MM/yyyy");
    /** The one sentence about what an idea is; the window shows it as the tooltip of its heading. */
    public static final String MEANING = "Vorschläge aus Regeln und gemessenen Kursen, keine Anlageberatung. Die Entscheidung triffst du.";

    private IdeaText() {
    }

    /** "52,30 $"; below one unit with four decimals. */
    public static String price(BigDecimal value, String currency) {
        return value == null ? "–" : number(value.doubleValue(), Math.abs(value.doubleValue()) < 1 ? 4 : 2) + sign(currency);
    }

    public static String price(double value, String currency) {
        return price(PriceLevels.price(value), currency);
    }

    private static String sign(String currency) {
        if (currency == null || currency.isBlank()) return "";
        return switch (currency) {
            case "EUR" -> " €";
            case "USD" -> " $";
            case "GBP" -> " £";
            default -> " " + currency;
        };
    }

    /** "4,2 %", without a sign. */
    public static String share(double percent) {
        return number(percent, 1) + " %";
    }

    /** "+4,2 %"; a value that rounds to nothing carries no sign. */
    public static String percent(double value) {
        double rounded = Math.round(value * 10) / 10.0;
        return rounded == 0 ? "0,0 %" : (rounded > 0 ? "+" : "−") + number(Math.abs(rounded), 1) + " %";
    }

    /** "+1,3 Punkte": the difference of two percentages. */
    public static String points(double value) {
        double rounded = Math.round(value * 10) / 10.0;
        return (rounded > 0 ? "+" : rounded < 0 ? "−" : "") + number(Math.abs(rounded), 1) + (Math.abs(rounded) == 1 ? " Punkt" : " Punkte");
    }

    public static String number(double value, int decimals) {
        DecimalFormat format = new DecimalFormat("#,##0" + (decimals > 0 ? "." + "0".repeat(decimals) : ""), DecimalFormatSymbols.getInstance(Locale.GERMANY));
        return format.format(value);
    }

    /** "210 Mio. $", rounded so that it can be read at a glance. */
    public static String amount(double value, String currency) {
        double size = Math.abs(value);
        String text = size >= 1e9 ? number(value / 1e9, size >= 1e10 ? 0 : 1) + " Mrd." : size >= 1e6 ? number(value / 1e6, size >= 1e7 ? 0 : 1) + " Mio."
                : number(value, 0);
        return text + sign(currency);
    }

    /** "4. Februar", with the year when it is not the one of {@code today}. */
    public static String day(LocalDate day, LocalDate today) {
        return (today != null && day.getYear() == today.getYear() ? DAY : DAY_YEAR).format(day);
    }

    /** "heute", "morgen", "in 5 Tagen", "am 4. Februar". */
    public static String ahead(LocalDate day, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, day);
        if (days == 0) return "heute";
        if (days == 1) return "morgen";
        if (days == 2) return "übermorgen";
        if (days > 2 && days < 14) return "in " + days + " Tagen";
        return "am " + day(day, today);
    }

    /** How old something is: "von heute", "von gestern", "seit 5 Tagen". */
    public static String age(LocalDate day, LocalDate today) {
        long days = ChronoUnit.DAYS.between(day, today);
        if (days <= 0) return "von heute";
        if (days == 1) return "von gestern";
        return "seit " + days + " Tagen";
    }

    /** "Risiko 4,0 %, Chance 9,1 %". */
    public static String odds(PriceLevels levels) {
        return "Risiko " + share(levels.riskPercent()) + ", Chance " + share(levels.chancePercent());
    }

    /** "2,3-mal das Risiko". */
    public static String ratio(PriceLevels levels) {
        return number(levels.ratio(), 1) + "-mal das Risiko";
    }

    /** "41 % von 214 Fällen mit Gewinn, im Mittel +1,1 %"; says so when there are too few. */
    public static String brief(TrackRecord record) {
        if (record == null) return "Nicht gemessen";
        if (!record.enough()) return record.cases() == 0 ? "Noch kein Fall" : "Erst " + cases(record.cases());
        return Math.round(record.gainRate()) + " % von " + cases(record.cases()).replace("Fälle", "Fällen")
                + (record.followed() ? " mit Gewinn" : " nach " + record.days() + " Tagen höher") + ", im Mittel " + percent(record.mean());
    }

    /** The whole measurement in a few sentences: how often, how it ended, and whether that is better than usual. */
    public static String sentence(TrackRecord record) {
        if (record == null) return "Für diese Idee gibt es keine Messung an früheren Kursen.";
        if (!record.enough()) {
            return record.cases() == 0 ? "Dieselbe Regel kam in den gespeicherten Kursen noch nicht vor."
                    : "Dieselbe Regel kam bisher " + times(record.cases()) + " vor, das ist zu wenig für eine Quote.";
        }
        StringBuilder text = new StringBuilder("Dieselbe Regel schlug von " + MONTH.format(record.from()) + " bis " + MONTH.format(record.to())
                + " bei " + number(record.securities(), 0) + (record.securities() == 1 ? " Wert " : " Werten ") + times(record.cases()) + " an. ");
        if (record.followed()) {
            text.append(Math.round(record.hitRate())).append(" % erreichten das Ziel vor dem Stopp, ").append(Math.round(record.gainRate()))
                    .append(" % endeten mit Gewinn. Im Mittel blieben nach Kosten ").append(percent(record.mean())).append(" je Fall");
        } else {
            text.append("Nach ").append(record.days()).append(" Handelstagen standen ").append(Math.round(record.gainRate()))
                    .append(" % höher, im Mittel blieben nach Kosten ").append(percent(record.mean()));
        }
        if (record.usual() == null) return text.append('.').toString();
        return text.append(record.followed() ? ", ein Kauf derselben Werte an einem beliebigen Tag brachte " : ", vergleichbare Werte brachten in derselben Zeit ")
                .append(percent(record.usual())).append(". ").append(verdict(record)).toString();
    }

    /** What the measurement is worth, in one sentence. */
    public static String verdict(TrackRecord record) {
        if (record == null || !record.enough()) return "Zu wenige Fälle für eine Aussage.";
        if (record.proven()) return "Das ist ein messbarer Vorteil.";
        if (record.advantage() > 0) {
            return record.mean() <= 0 ? "Besser als üblich, aber nach Kosten blieb nichts übrig." : "Der Unterschied ist nicht größer als der Zufall.";
        }
        return record.certainty() >= 1 ? "Das war messbar schlechter als üblich." : "Ein Vorteil ist nicht messbar.";
    }

    private static String cases(int count) {
        return number(count, 0) + (count == 1 ? " Fall" : " Fälle");
    }

    private static String times(int count) {
        return count == 1 ? "einmal" : number(count, 0) + "-mal";
    }

    /** "interessant, wenn sie über 52,00 $ schließt". */
    public static String condition(WatchIdea watch) {
        String mark = price(watch.mark(), watch.security().currency());
        if (watch.atClose()) return "interessant, wenn sie " + (watch.above() ? "über " : "unter ") + mark + " schließt";
        return "interessant, wenn sie " + (watch.above() ? "auf " + mark + " steigt" : "auf " + mark + " zurückkommt");
    }

    /** How an idea stands or ended: "läuft, +2,1 %", "Ziel erreicht am 4. Dezember, +8,9 % nach Kosten". */
    public static String outcome(IdeaOutcome outcome, LocalDate today) {
        if (!outcome.closed()) return "läuft, " + percent(outcome.percent());
        return outcome.state().label() + " am " + day(outcome.day(), today) + ", " + percent(outcome.afterCosts()) + " nach Kosten";
    }

    /** The latest day the idea ends by itself, counted in the trading days of its market. */
    public static LocalDate ends(TradeIdea idea) {
        return MarketDays.plus(idea.security().market(), idea.session(), idea.horizon().sessions());
    }

    /** Whether a currency code is one; for figures typed by a model. */
    static boolean currency(String code) {
        try {
            return code != null && Currency.getInstance(code) != null;
        } catch (IllegalArgumentException unknown) {
            return false;
        }
    }
}
