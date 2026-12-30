package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import com.aresstack.aitrader.domain.Trend;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads what German news agencies write about an analyst's call: the headline, e.g. "DZ Bank hebt fairen Wert für
 * Beispiel auf 20,50 Euro - 'Halten'", and the report behind it, which names the old values as well. Everything is
 * recognised by its words; what a text does not say for certain stays empty.
 */
public final class AnalystWords {
    private static final String NUMBER = "(\\d{1,3}(?:\\.\\d{3})+(?:,\\d+)?|\\d+(?:[.,]\\d+)?)";
    /** Longer words first, so that "HK-Dollar" is not read as "Dollar". */
    private static final String MONEY = "((?:US-|HK-|Hongkong-|kanadische |australische |Singapur-)?Dollar|Euro|EUR|€|USD|US\\$|\\$|(?:Schweizer )?Franken|CHF|SFr\\.?"
            + "|Pence|GBX|GBp|Pfund|GBP|£|Yen|JPY|(?:dänische |norwegische |schwedische )?Kronen|DKK|NOK|SEK|Zloty|PLN|Yuan|Renminbi|CNY|Won|KRW|HKD|CAD|AUD)";
    private static final String TARGET = "\\b(?:Kursziel|Ziel|Faire[rn]? Wert|Fair Value)";
    private static final String UP_WORD = "hoch|rauf|herauf|höher|angehoben|erhöht";
    private static final String DOWN_WORD = "runter|herunter|tiefer|niedriger|gesenkt|reduziert";
    private static final String GRADES = "(?:(?:conviction|strong|sector) )?(?:buy(?: list)?|sell|overweight|underweight|outperform|underperform|perform)|add|accumulate|reduce|hold"
            + "|neutral|equal[- ]?weight|market[- ]?perform|market[- ]?weight|peer[- ]?perform|in[- ]?line|kaufen|halten|verkaufen|aufstocken|akkumulieren|reduzieren"
            + "|übergewichten|untergewichten|gleichgewichten|marktgewichten|positive?|negative?";
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    private static final Pattern PREFIX = Pattern.compile("^(?:(?:WDH|KORREKTUR\\S*|ANALYSE(?:-FLASH)?|ANALYSEN?|AKTIE IM FOKUS)(?:/[^:]{0,20})?\\s*:\\s*)+", FLAGS);
    private static final Pattern VERB = Pattern.compile("^(.{2,45}?)\\s+(hebt|erhöht|steigert|senkt|reduziert|kürzt|belässt|bestätigt|behält|startet|beginnt|nimmt|stuft"
            + "|setzt|streicht|stellt|sieht|bleibt|rät|empfiehlt)\\s+(.+)$", FLAGS);
    private static final Pattern QUOTED = Pattern.compile("(?<=^|[\\s(])'([^']{2,40})'(?=$|[\\s,.;:)-])");
    private static final Pattern BARE_GRADE = Pattern.compile("(?:\\bauf|\\bmit|\\s[-–:;])\\s+(" + GRADES + ")(?=\\s*(?:$|[-–,;.]|und\\b|wieder\\b|auf\\b|belassen\\b|bestätigt\\b))", FLAGS);
    /** The number right behind the word: "Ziel 22,70 Euro", "Ziel hoch auf 19 Euro", "Fairer Wert 16 (15) Euro". */
    private static final Pattern NEAR = Pattern.compile(TARGET + "\\s*(" + UP_WORD + "|" + DOWN_WORD + ")?\\s*(?:auf|bei|von|:)?\\s*" + NUMBER + "(?:\\s*\\(\\s*" + NUMBER
            + "\\s*\\))?(?:\\s*" + MONEY + "|(?=\\s*(?:$|[-–;])))(?![\\p{L}%])", FLAGS);
    /** The share in between: "Ziel für Beispiel von 18 auf 19 Euro". */
    private static final Pattern FAR = Pattern.compile(TARGET + "\\s+(?:für|von|bei)\\s+.+?\\s(?:von\\s+" + NUMBER + "\\s+(?:" + MONEY + "\\s+)?)?auf\\s+" + NUMBER + "(?:\\s*\\(\\s*" + NUMBER
            + "\\s*\\))?(?:\\s*" + MONEY + "|(?=\\s*(?:$|[-–;])))(?![\\p{L}%])", FLAGS);
    private static final Pattern MOVED = Pattern.compile("\\bvon\\s+" + NUMBER + "\\s+(?:" + MONEY + "\\s+)?auf\\s+" + NUMBER + "\\s*" + MONEY, FLAGS);
    private static final Pattern AMOUNT = Pattern.compile(NUMBER + "\\s*" + MONEY, FLAGS);
    private static final Pattern REGRADED = Pattern.compile("\\bvon\\s+'([^']{2,40})'\\s+auf\\s+'([^']{2,40})'", FLAGS);

    /**
     * What one text says about a call.
     *
     * @param verdict         the house's word for its advice, e.g. "Equal-weight"; empty when the text names none
     * @param previousVerdict its word before, empty when not named
     */
    public record Call(String house, String verdict, String previousVerdict, Trend ratingTrend, BigDecimal target, BigDecimal previousTarget,
                       Trend targetTrend, String currency) {
        private static final Call NOTHING = new Call("", "", "", Trend.UNKNOWN, null, null, Trend.UNKNOWN, "");

        /** True when the text says something about an advice or a price target. */
        public boolean known() {
            return !verdict.isEmpty() || target != null;
        }
    }

    private AnalystWords() {
    }

    // ── Headline ───────────────────────────────────────────────

    /** Who says what in a headline. */
    public static Call headline(String title) {
        String text = PREFIX.matcher(plain(title)).replaceFirst("");
        if (text.isEmpty()) return Call.NOTHING;
        Matcher sentence = VERB.matcher(text);
        boolean said = sentence.matches();
        String house = said ? AnalystHouses.name(sentence.group(1)) : "";
        String rest = said ? sentence.group(3) : text;
        Trend verb = said ? direction(sentence.group(2).toLowerCase(Locale.GERMAN), rest) : Trend.UNKNOWN;
        boolean aboutTarget = Pattern.compile("^(?:das |den )?" + TARGET, FLAGS).matcher(rest).find();
        String verdict = verdict(rest);

        BigDecimal target = null;
        BigDecimal before = null;
        String currency = "";
        Trend targetTrend = Trend.UNKNOWN;
        Matcher near = NEAR.matcher(rest);
        Matcher far = FAR.matcher(rest);
        if (near.find()) {
            target = number(near.group(2));
            before = number(near.group(3));
            currency = currency(near.group(4));
            targetTrend = word(near.group(1));
        } else if (far.find()) {
            target = number(far.group(3));
            before = number(far.group(1) == null ? far.group(4) : far.group(1));
            currency = currency(far.group(5) == null ? far.group(2) : far.group(5));
        }
        Trend ratingTrend;
        if (aboutTarget) {
            // Only the target is worth a headline then; the advice behind it was kept.
            ratingTrend = verdict.isEmpty() ? Trend.UNKNOWN : Trend.SAME;
            if (targetTrend == Trend.UNKNOWN) targetTrend = verb;
        } else {
            ratingTrend = verb;
            boolean both = Pattern.compile("\\bund\\s+(?:das\\s+|den\\s+)?" + TARGET, FLAGS).matcher(rest).find();
            // "belässt … Ziel 22 Euro" leaves both as they were; "senkt … - Ziel 19 Euro" says nothing about the target before.
            if (target != null && targetTrend == Trend.UNKNOWN && (both || verb == Trend.SAME || verb == Trend.NEW)) targetTrend = verb;
        }
        if (target == null) targetTrend = aboutTarget ? targetTrend : Trend.UNKNOWN;
        if (before != null && contradicts(targetTrend, before, target)) before = null;
        return new Call(house, verdict, "", ratingTrend, target, before, targetTrend, currency);
    }

    /** The advice of a headline: the last quoted word that is one, otherwise a bare one where an advice stands. */
    private static String verdict(String text) {
        String found = "";
        Matcher quoted = QUOTED.matcher(text);
        int from = 0;
        while (quoted.find(from)) {
            String word = quoted.group(1).strip();
            if (Recommendation.parse(word) != Recommendation.OTHER && !word.toLowerCase(Locale.ROOT).contains("watch")) found = word.replaceAll("(?i) list$", "");
            from = quoted.end();
        }
        if (!found.isEmpty()) return found;
        Matcher bare = BARE_GRADE.matcher(text);
        while (bare.find()) found = bare.group(1);
        return found;
    }

    private static Trend direction(String verb, String rest) {
        return switch (verb) {
            case "hebt", "erhöht", "steigert" -> Trend.UP;
            case "senkt", "reduziert", "kürzt" -> Trend.DOWN;
            case "belässt", "bestätigt", "behält", "bleibt" -> Trend.SAME;
            case "startet", "beginnt" -> Trend.NEW;
            // "nimmt Beispiel mit 'Buy' wieder auf", but not "nimmt Beispiel von der 'Conviction Buy List'".
            case "nimmt" -> rest.matches("(?i).*\\bmit\\b.*") ? Trend.NEW : Trend.UNKNOWN;
            case "stuft" -> rest.matches("(?iu).*\\b(hoch|herauf|rauf)\\b.*") ? Trend.UP : rest.matches("(?iu).*\\b(ab|herab|herunter|runter|zurück)\\b.*") ? Trend.DOWN : Trend.UNKNOWN;
            default -> Trend.UNKNOWN;
        };
    }

    // ── Report ─────────────────────────────────────────────────

    /**
     * The old and new values a report names: "hat das Kursziel für Beispiel von 20,50 auf 21,00 Euro angehoben",
     * "von "Buy" auf "Neutral" abgestuft". Values without their old ones stand in the headline already.
     */
    public static Call report(String report) {
        String text = plain(report);
        String verdict = "";
        String previousVerdict = "";
        Matcher regraded = REGRADED.matcher(text);
        if (regraded.find() && Recommendation.parse(regraded.group(1)) != Recommendation.OTHER && Recommendation.parse(regraded.group(2)) != Recommendation.OTHER) {
            previousVerdict = regraded.group(1).strip();
            verdict = regraded.group(2).strip();
        }
        BigDecimal target = null;
        BigDecimal before = null;
        String currency = "";
        Matcher about = Pattern.compile(TARGET, FLAGS).matcher(text);
        Matcher moved = MOVED.matcher(text);
        while (target == null && about.find() && moved.find(about.end())) {
            String between = text.substring(about.end(), moved.start());
            // Another amount in between: what moves behind it is something else, such as the profit.
            if (between.length() > 200 || AMOUNT.matcher(between).find()) continue;
            before = number(moved.group(1));
            target = number(moved.group(3));
            currency = currency(moved.group(4));
        }
        if (verdict.isEmpty() && target == null) return Call.NOTHING;
        return new Call("", verdict, previousVerdict, Trend.UNKNOWN, target, before, Trend.between(before, target), currency);
    }

    // ── Rating ─────────────────────────────────────────────────

    /**
     * One row of a provider's list as a rating.
     *
     * @param title  the headline
     * @param source the house as the list names it, often cut off
     * @param report text of the report behind the headline, empty when it was not read
     */
    public static AnalystRating rating(String title, String source, String report, LocalDate date, LocalTime time, String link) {
        Call said = headline(title);
        Call more = report(report);
        // The report only adds to what the headline says; where both name the target they have to agree.
        boolean fits = more.target() == null || said.target() == null || more.target().compareTo(said.target()) == 0;
        Recommendation now = Recommendation.parse(said.verdict());
        boolean regraded = !more.verdict().isEmpty() && (said.verdict().isEmpty() || Recommendation.parse(more.verdict()) == now);
        Recommendation previous = regraded ? Recommendation.parse(more.previousVerdict()) : null;
        if (said.ratingTrend() != Trend.UNKNOWN && previous != null && Recommendation.between(previous, now) != said.ratingTrend()) previous = null;
        BigDecimal target = said.target() != null ? said.target() : fits ? more.target() : null;
        BigDecimal before = said.previousTarget() != null ? said.previousTarget() : fits ? more.previousTarget() : null;
        if (contradicts(said.targetTrend(), before, target)) before = null;
        String house = AnalystHouses.name(source);
        // The headline writes the name out; without one the list has to do.
        if (!said.house().isEmpty()) house = said.house();
        return new AnalystRating(house, date, null, said.verdict().isEmpty() && regraded ? more.verdict() : said.verdict(), previous, target,
                target == null ? "" : said.currency().isEmpty() ? more.currency() : said.currency(), plainTitle(title), said.ratingTrend(), before, said.targetTrend(), time, link);
    }

    /** An old value that does not fit the direction belongs to something else. */
    private static boolean contradicts(Trend trend, BigDecimal before, BigDecimal now) {
        if (before == null || now == null || trend == null || trend == Trend.UNKNOWN) return false;
        return Trend.between(before, now) != trend;
    }

    // ── Words ──────────────────────────────────────────────────

    private static Trend word(String text) {
        if (text == null) return Trend.UNKNOWN;
        return text.toLowerCase(Locale.GERMAN).matches(UP_WORD) ? Trend.UP : Trend.DOWN;
    }

    /** One kind of quotation mark, blank and dash. */
    private static String plain(String text) {
        if (text == null) return "";
        return text.replaceAll("[„“”»«‚‘’‹›`´\"]", "'").replaceAll("[–—−]", "-").replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
    }

    /** The headline as shown, without the agency's own marks in front. */
    private static String plainTitle(String title) {
        return title == null ? "" : PREFIX.matcher(title.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip()).replaceFirst("");
    }

    /** "1.250", "22,70" and "22.70"; three digits behind a dot are thousands. */
    private static BigDecimal number(String text) {
        if (text == null) return null;
        String digits = text.matches("\\d{1,3}(?:\\.\\d{3})+(?:,\\d+)?") ? text.replace(".", "") : text;
        return new BigDecimal(digits.replace(',', '.'));
    }

    private static String currency(String word) {
        if (word == null) return "";
        String lower = word.toLowerCase(Locale.GERMAN).strip();
        return switch (lower) {
            case "euro", "eur", "€" -> "EUR";
            case "dollar", "us-dollar", "usd", "us$", "$" -> "USD";
            case "hk-dollar", "hongkong-dollar", "hkd" -> "HKD";
            case "kanadische dollar", "cad" -> "CAD";
            case "australische dollar", "aud" -> "AUD";
            case "singapur-dollar" -> "SGD";
            case "franken", "schweizer franken", "chf", "sfr", "sfr." -> "CHF";
            case "pence", "gbx" -> "GBX";
            case "pfund", "gbp", "£" -> word.equals("GBp") ? "GBX" : "GBP";
            case "yen", "jpy" -> "JPY";
            case "dänische kronen", "dkk" -> "DKK";
            case "norwegische kronen", "nok" -> "NOK";
            case "schwedische kronen", "sek" -> "SEK";
            case "zloty", "pln" -> "PLN";
            case "yuan", "renminbi", "cny" -> "CNY";
            case "won", "krw" -> "KRW";
            // Which kronen, a headline does not say.
            default -> "Kronen";
        };
    }
}
