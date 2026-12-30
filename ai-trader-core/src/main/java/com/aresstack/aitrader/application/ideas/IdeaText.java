package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ProductPrice;
import com.aresstack.aitrader.domain.ideas.TrackRecord;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Locale;

/** Puts ideas into the words and figures the window, the start page and the advisors all use. */
public final class IdeaText {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);
    private static final DateTimeFormatter DAY_YEAR = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MM/yyyy");
    private static final DateTimeFormatter MONTH_NAME = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.GERMANY);
    /** The one sentence about what an idea is; the window shows it as the tooltip of its heading. */
    public static final String MEANING = "Vorschläge aus Regeln und gemessenen Kursen, keine Anlageberatung. Die Entscheidung triffst du.";
    /** How {@link #warrant(TrackRecord)} was reckoned; belongs near that sentence. */
    public static final String WARRANT = EvidenceText.WARRANT + " Gekauft und verkauft wird in denselben Momenten wie bei der Aktie.";

    private IdeaText() {
    }

    /** "52,30 $"; below one unit with three decimals, as warrants are quoted, or four where they matter. */
    public static String price(BigDecimal value, String currency) {
        if (value == null) return "–";
        int decimals = Math.abs(value.doubleValue()) >= 1 ? 2 : value.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().scale() > 3 ? 4 : 3;
        return number(value.doubleValue(), decimals) + sign(currency);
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

    /** "50 $", "52,50 $": a price somebody chose, without needless zeros. */
    public static String level(BigDecimal value, String currency) {
        if (value == null) return "–";
        int decimals = Math.max(0, value.stripTrailingZeros().scale());
        return number(value.doubleValue(), decimals == 1 ? 2 : Math.min(4, decimals)) + sign(currency);
    }

    /** "Call 50 $ bis 18. Juni 2027", "Turbo Long, Knock-out bei 44 $", "Discount-Zertifikat, Cap 58 $, bis 19. März 2027". */
    public static String product(IdeaProduct product) {
        DerivativeTerms terms = product.terms();
        String currency = terms.underlyingCurrency();
        StringBuilder text = new StringBuilder(product.type().label());
        if (product.type().hasBarrier()) {
            text.append(", Knock-out bei ").append(level(terms.barrier() == null ? terms.strike() : terms.barrier(), currency));
        } else {
            if (terms.strike() != null) text.append(' ').append(level(terms.strike(), currency));
            if (terms.cap() != null) text.append(", Cap ").append(level(terms.cap(), currency));
            if (terms.barrier() != null) text.append(", Barriere ").append(level(terms.barrier(), currency));
        }
        if (terms.maturity() != null) text.append(terms.cap() != null || terms.barrier() != null ? ", bis " : " bis ").append(DAY_YEAR.format(terms.maturity()));
        return text.toString();
    }

    /** "Call 50 $, Juni 2027", "Turbo Long 44 $", "Discount 58 $, März 2027": enough to tell the products of one idea apart. */
    public static String shortly(IdeaProduct product) {
        DerivativeTerms terms = product.terms();
        BigDecimal mark = product.type().hasBarrier() && terms.barrier() != null ? terms.barrier() : terms.cap() != null ? terms.cap()
                : terms.strike() != null ? terms.strike() : terms.barrier();
        return product.type().label().replace("-Zertifikat", "") + (mark == null ? "" : " " + level(mark, terms.underlyingCurrency()))
                + (terms.maturity() == null ? "" : ", " + MONTH_NAME.format(terms.maturity()));
    }

    /** "WKN DEMO4C, Demobank, Hebel 5,1, Spanne 0,7 %": where to find a real product and what it costs to trade; empty for a typical one. */
    public static String paper(IdeaProduct product) {
        if (product.typical()) return "";
        List<String> parts = new ArrayList<>();
        InstrumentRef paper = product.terms().product();
        parts.add(paper.wkn().isEmpty() ? "ISIN " + paper.isin() : "WKN " + paper.wkn());
        if (!product.terms().issuer().isBlank()) parts.add(product.terms().issuer());
        if (product.kind() != TraderProfile.Product.CERTIFICATE) parts.add("Hebel " + number(Math.abs(product.leverage()), 1));
        parts.add("Spanne " + number(product.spread() / product.price() * 100, 1) + " %");
        return String.join(", ", parts);
    }

    /** "am Ziel +69 %, am Stopp −43 %": what the product makes of the two marks of the share. */
    public static String odds(IdeaProduct product) {
        return "am Ziel " + whole(product.chancePercent()) + ", am Stopp " + whole(-product.riskPercent());
    }

    /** "+69 %": for figures that are too rough for a decimal. */
    public static String whole(double percent) {
        long rounded = Math.round(percent);
        return rounded == 0 ? "0 %" : (rounded > 0 ? "+" : "−") + number(Math.abs(rounded), 0) + " %";
    }

    /** "teuer bewertet": what a buyer pays compared with the last twelve months. */
    public static String level(ProductPrice price) {
        return price.level().label() + " bewertet";
    }

    /**
     * "Wird die Aktie ruhiger, sind es am Ziel statt +29 % nur noch +12 %."; empty where that would hardly be noticed. A share
     * that is quiet already does not calm down any more, there it is the market that expects too much.
     */
    public static String calm(ProductPrice price) {
        return !price.fades() ? "" : (price.excited() ? "Wird die Aktie ruhiger" : "Erwartet der Markt wieder die übliche Schwankung") + ", sind es am Ziel statt "
                + whole(price.hoped()) + " nur noch " + whole(price.calm()) + ".";
    }

    /** The figures behind {@link #level(ProductPrice)} and {@link #calm}. */
    public static String basis(ProductPrice price) {
        return price.compared().explanation() + (price.fades() ? " Gerechnet ist derselbe Kurs am selben Tag, aber mit " + fluctuation(price.usual()) + " statt "
                + fluctuation(price.compared().implied()) + " erwarteter Schwankung. " + (price.excited() ? "Nach einem Rückgang geht sie meist zurück, sobald sich der Kurs erholt. " : "")
                + "Knock-outs hängen davon nicht ab, Discount-Optionsscheine weniger." : "");
    }

    private static String fluctuation(double fraction) {
        return number(fraction * 100, 0) + " %";
    }

    /** What the figures of a product rest on, for whoever wants to check them. */
    public static String basis(IdeaProduct product) {
        List<String> parts = new ArrayList<>();
        if (product.volatility() > 0) {
            parts.add(fluctuation(product.volatility()) + " Schwankung im Jahr" + (product.typical() ? " (die der letzten Monate und ein Aufschlag)" : ""));
            parts.add(product.rate() == 0 ? "ohne Zinsen" : number(product.rate() * 100, 1) + " % Zinsen");
        }
        if (product.euros() != null && !"EUR".equals(product.terms().underlyingCurrency())) {
            parts.add("einem Euro zu " + number(1 / product.euros(), 2) + sign(product.terms().underlyingCurrency()));
        }
        parts.add(price(product.spread(), product.currency()) + " Abstand zwischen An- und Verkauf");
        return "Gerechnet mit " + String.join(", ", parts) + ", für den " + DAY.format(product.until()) + ", den letzten Tag der Idee."
                + (product.volatility() > 0 ? " Stehen Ziel oder Stopp früher da, ist der Schein etwas mehr wert." : "")
                + (product.typical() ? " Genau diesen Schein gibt niemand aus, er zeigt, worauf es beim Suchen ankommt." : "");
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

    /** "Mit einem Optionsschein im Mittel +3 % (sonst +1 %), in 44 % mit Gewinn (sonst 41 %)."; empty where nothing can be said. */
    public static String warrant(TrackRecord record) {
        return record == null ? "" : record.withWarrant().map(warrant -> "Mit einem Optionsschein im Mittel " + whole(warrant.mean()) + " (sonst " + whole(warrant.usualMean()) + "), in "
                + number(warrant.gains(), 0) + " % mit Gewinn (sonst " + number(warrant.usualGains(), 0) + " %).").orElse("");
    }

    /** What the measurement says against an idea; there is always something, because no rule is always right. */
    public static String doubt(TrackRecord record) {
        if (record == null) return "Ob solche Ideen aufgehen, ist an früheren Kursen nicht gemessen.";
        if (!record.enough()) return record.cases() == 0 ? "Die Regel kam in den gespeicherten Kursen noch nicht vor." : "Die Regel kam erst " + times(record.cases()) + " vor, das ist zu wenig für eine Quote.";
        if (record.mean() <= 0) return "Für sich allein hat die Regel bisher nichts gebracht: im Mittel " + percent(record.mean()) + " je Fall nach Kosten.";
        if (record.usual() != null && record.advantage() <= 0) {
            return "Die Regel war bisher nicht besser als " + (record.followed() ? "ein Kauf an einem beliebigen Tag" : "vergleichbare Werte") + ": sonst waren es " + percent(record.usual()) + ".";
        }
        return Math.round(100 - record.gainRate()) + " % der früheren Fälle " + (record.followed() ? "endeten mit Verlust." : "standen nach " + record.days() + " Tagen tiefer.");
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
        return count(count, "Fall", "Fälle");
    }

    /** "1 Idee", "42 Ideen". */
    public static String count(int count, String one, String many) {
        return number(count, 0) + " " + (count == 1 ? one : many);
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

    /** How long an idea ran and how it ended: "Ziel erreicht nach 14 Handelstagen", "Läuft seit 5 Handelstagen". */
    public static String ended(IdeaOutcome outcome) {
        String days = outcome.sessions() == 1 ? "einem Handelstag" : number(outcome.sessions(), 0) + " Handelstagen";
        if (outcome.closed()) return outcome.state().label() + " nach " + days;
        return outcome.sessions() == 0 ? "Gerade erst vorgeschlagen" : "Läuft seit " + days;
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
