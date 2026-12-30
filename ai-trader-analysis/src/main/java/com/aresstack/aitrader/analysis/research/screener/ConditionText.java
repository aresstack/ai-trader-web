package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.indicator.IndicatorParameter;
import com.aresstack.aitrader.analysis.indicator.IndicatorPlacement;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.research.screener.Condition.Comparison;
import com.aresstack.aitrader.analysis.research.screener.Condition.InSector;
import com.aresstack.aitrader.analysis.research.screener.Condition.PatternSeen;
import com.aresstack.aitrader.analysis.research.screener.Condition.Relation;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Conditions as text, in two forms. {@link #write} gives the short form that is stored and that the advisors write
 * ({@code change <= -4}, {@code price > sma(200)}, {@code sma(50) crosses above sma(200) within 3},
 * {@code pattern bullish in 5: double-bottom|triangle}, {@code sector: Technologie|Halbleiter}); {@link #read} takes it
 * back. {@link #describe} says the same in the user's words.
 */
public final class ConditionText {
    /** The short form in a few lines, for whoever has to write it without seeing the program. */
    public static final String GRAMMAR = """
            One condition per line:
              <operand> >= <operand>            also <=, > and <
              <operand> between <number> and <number>
              <operand> crosses above <operand> within <trading days>      or: crosses below
              <operand> rises <trading days>    is higher than that many trading days ago; or: falls
              pattern in <trading days>         any chart or candle pattern; add bullish, bearish or neutral after "pattern"
              pattern in <trading days>: double-bottom|hammer      only these kinds
              sector: Technologie|Halbleiter    any of these sectors or industries
            An operand is a number, a measure such as change, from_high, volume_ratio, pe, dividend_yield, or an
            indicator on daily bars such as sma(200), ema(20), rsi(14), macd(12,26,9).signal, bollinger(20,2).lower.""";

    private static final Pattern CROSSES = Pattern.compile("(.+?)\\s+crosses\\s+(above|below)\\s+(.+?)(?:\\s+within\\s+(\\d+))?");
    private static final Pattern BETWEEN = Pattern.compile("(.+?)\\s+between\\s+(.+?)\\s+and\\s+(.+)");
    private static final Pattern MOVES = Pattern.compile("(.+?)\\s+(rises|falls)(?:\\s+(\\d+))?");
    private static final Pattern COMPARES = Pattern.compile("(.+?)\\s*(<=|>=|<|>)\\s*(.+)");
    private static final Pattern PATTERNS = Pattern.compile("pattern(?:\\s+(bullish|bearish|neutral))?(?:\\s+in\\s+(\\d+))?(?:\\s*:\\s*(.+))?");
    private static final Pattern INDICATOR = Pattern.compile("([a-z_]+)\\s*(?:\\(([^)]*)\\))?(?:\\.([a-z0-9_]+))?");
    private static final int USUAL_PATTERN_DAYS = 5, USUAL_MOVE_DAYS = 20;

    private ConditionText() {
    }

    // ── The stored form ─────────────────────────────────────────

    public static String write(Condition condition) {
        return switch (condition) {
            case Comparison one -> switch (one.relation()) {
                case ABOVE -> write(one.left()) + " >= " + write(one.right());
                case BELOW -> write(one.left()) + " <= " + write(one.right());
                case BETWEEN -> write(one.left()) + " between " + write(one.right()) + " and " + write(one.upper());
                case CROSSED_ABOVE -> write(one.left()) + " crosses above " + write(one.right()) + " within " + one.days();
                case CROSSED_BELOW -> write(one.left()) + " crosses below " + write(one.right()) + " within " + one.days();
                case RISING -> write(one.left()) + " rises " + one.days();
                case FALLING -> write(one.left()) + " falls " + one.days();
            };
            case PatternSeen seen -> "pattern" + (seen.direction() == null ? "" : " " + seen.direction().name().toLowerCase(Locale.ROOT))
                    + " in " + seen.days() + (seen.kinds().isEmpty() ? ""
                    : ": " + seen.kinds().stream().map(PatternKind::id).collect(Collectors.joining("|")));
            case InSector sector -> "sector: " + String.join("|", names(sector));
        };
    }

    public static String write(Operand operand) {
        return switch (operand) {
            case Operand.OfMeasure one -> one.measure().id();
            case Operand.Fixed fixed -> plain(fixed.value());
            case Operand.OfIndicator indicator -> {
                IndicatorSpec spec = indicator.spec();
                String parameters = spec.type().parameters().stream().filter(parameter -> !parameter.level())
                        .map(parameter -> plain(spec.value(parameter.key()))).collect(Collectors.joining(","));
                yield spec.type().name().toLowerCase(Locale.ROOT) + "(" + parameters + ")"
                        + (indicator.line().isEmpty() ? "" : "." + indicator.line());
            }
        };
    }

    /**
     * @throws IllegalArgumentException when the line is none; the message says which part is not understood
     */
    public static Condition read(String line) {
        String text = line == null ? "" : line.strip();
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.isEmpty()) throw new IllegalArgumentException("Die Bedingung ist leer.");
        if (lower.startsWith("sector:") || lower.startsWith("branche:")) return sector(text.substring(text.indexOf(':') + 1));
        Matcher pattern = PATTERNS.matcher(lower);
        if (pattern.matches()) {
            Set<PatternKind> kinds = EnumSet.noneOf(PatternKind.class);
            if (pattern.group(3) != null) {
                for (String id : pattern.group(3).split("[|,]")) {
                    kinds.add(PatternKind.byId(id.strip()).orElseThrow(() -> new IllegalArgumentException("Das Muster „" + id.strip() + "“ gibt es nicht.")));
                }
            }
            return new PatternSeen(kinds, pattern.group(1) == null ? null : PatternDirection.valueOf(pattern.group(1).toUpperCase(Locale.ROOT)),
                    pattern.group(2) == null ? USUAL_PATTERN_DAYS : days(pattern.group(2)));
        }
        Matcher crosses = CROSSES.matcher(lower);
        if (crosses.matches()) {
            return new Comparison(operand(crosses.group(1)), crosses.group(2).equals("above") ? Relation.CROSSED_ABOVE : Relation.CROSSED_BELOW,
                    operand(crosses.group(3)), null, crosses.group(4) == null ? 1 : days(crosses.group(4)));
        }
        Matcher between = BETWEEN.matcher(lower);
        if (between.matches()) {
            return new Comparison(operand(between.group(1)), Relation.BETWEEN, operand(between.group(2)), operand(between.group(3)), 1);
        }
        Matcher moves = MOVES.matcher(lower);
        if (moves.matches()) {
            return new Comparison(operand(moves.group(1)), moves.group(2).equals("rises") ? Relation.RISING : Relation.FALLING, null, null,
                    moves.group(3) == null ? USUAL_MOVE_DAYS : days(moves.group(3)));
        }
        Matcher compares = COMPARES.matcher(lower);
        if (compares.matches()) {
            return new Comparison(operand(compares.group(1)), compares.group(2).startsWith(">") ? Relation.ABOVE : Relation.BELOW,
                    operand(compares.group(3)), null, 1);
        }
        throw new IllegalArgumentException("„" + text + "“ ist keine Bedingung. Zum Beispiel: change <= -4");
    }

    /** One condition per line; empty lines are skipped. */
    public static List<Condition> readAll(String lines) {
        List<Condition> conditions = new ArrayList<>();
        for (String line : (lines == null ? "" : lines).split("[\\r\\n;]+")) if (!line.isBlank()) conditions.add(read(line));
        return conditions;
    }

    public static Operand operand(String written) {
        String text = written.strip().toLowerCase(Locale.ROOT);
        Optional<Double> number = number(text);
        if (number.isPresent()) return Operand.of(number.get());
        Optional<Measure> measure = Measure.of(text);
        if (measure.isPresent()) return Operand.of(measure.get());
        Matcher matcher = INDICATOR.matcher(text);
        if (matcher.matches()) {
            Optional<IndicatorType> type = IndicatorType.parse(matcher.group(1).toUpperCase(Locale.ROOT));
            if (type.isPresent() && !type.get().fundamental()) {
                return new Operand.OfIndicator(parameters(type.get(), matcher.group(2)), matcher.group(3));
            }
        }
        throw new IllegalArgumentException("„" + written.strip() + "“ ist weder eine Zahl noch eine bekannte Kennzahl oder ein Indikator. Kennzahlen: "
                + java.util.Arrays.stream(Measure.values()).map(Measure::id).collect(Collectors.joining(", ")) + ".");
    }

    private static IndicatorSpec parameters(IndicatorType type, String written) {
        IndicatorSpec spec = IndicatorSpec.of(type);
        if (written == null || written.isBlank()) return spec;
        List<IndicatorParameter> adjustable = type.parameters().stream().filter(parameter -> !parameter.level()).toList();
        String[] parts = written.split(",");
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].strip();
            int equals = part.indexOf('=');
            String key = equals > 0 ? part.substring(0, equals).strip() : i < adjustable.size() ? adjustable.get(i).key() : "";
            String value = equals > 0 ? part.substring(equals + 1).strip() : part;
            if (adjustable.stream().noneMatch(parameter -> parameter.key().equals(key))) {
                throw new IllegalArgumentException(type.shortName() + " hat keinen Wert „" + part + "“.");
            }
            spec = spec.with(key, number(value).orElseThrow(() -> new IllegalArgumentException("„" + value + "“ ist keine Zahl.")));
        }
        return spec;
    }

    private static Condition sector(String names) {
        Set<Sector> sectors = EnumSet.noneOf(Sector.class);
        Set<String> industries = new LinkedHashSet<>();
        for (String name : names.split("\\|")) {
            if (name.isBlank()) continue;
            Optional<Sector> sector = Sector.of(name);
            if (sector.isPresent()) sectors.add(sector.get());
            else industries.add(name.strip());
        }
        return new InSector(sectors, industries);
    }

    private static int days(String text) {
        return text.length() > 4 ? StockFacts.YEAR : Integer.parseInt(text);
    }

    private static Optional<Double> number(String text) {
        try {
            return Optional.of(Double.parseDouble(text.replace("%", "").replace("−", "-").replace("+", "").strip()));
        } catch (NumberFormatException none) {
            return Optional.empty();
        }
    }

    private static String plain(double value) {
        return BigDecimal.valueOf(value).setScale(6, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static List<String> names(InSector condition) {
        List<String> names = new ArrayList<>();
        condition.sectors().forEach(sector -> names.add(sector.label()));
        condition.industries().stream().sorted().forEach(names::add);
        return names;
    }

    // ── The user's words ────────────────────────────────────────

    /** The condition in the user's words, e.g. "RSI 14 höchstens 30" or "SMA 50 kreuzt SMA 200 nach oben (letzte 3 Tage)". */
    public static String describe(Condition condition) {
        return switch (condition) {
            case Comparison one -> describe(one);
            case PatternSeen seen -> patterns(seen) + (seen.days() == 1 ? " am letzten Tag" : " in den letzten " + seen.days() + " Tagen");
            case InSector sector -> "Branche " + String.join(" oder ", names(sector));
        };
    }

    private static String describe(Comparison one) {
        String left = describe(one.left());
        boolean number = one.right() instanceof Operand.Fixed;
        return switch (one.relation()) {
            case ABOVE -> left + (number ? " mindestens " : " über ") + described(one.left(), one.right());
            case BELOW -> left + (number ? " höchstens " : " unter ") + described(one.left(), one.right());
            case BETWEEN -> left + " zwischen " + described(one.left(), one.right()) + " und " + described(one.left(), one.upper());
            case CROSSED_ABOVE -> left + " kreuzt " + described(one.left(), one.right()) + " nach oben" + lately(one.days());
            case CROSSED_BELOW -> left + " kreuzt " + described(one.left(), one.right()) + " nach unten" + lately(one.days());
            case RISING -> left + " steigt (gegenüber vor " + one.days() + (one.days() == 1 ? " Tag)" : " Tagen)");
            case FALLING -> left + " fällt (gegenüber vor " + one.days() + (one.days() == 1 ? " Tag)" : " Tagen)");
        };
    }

    private static String lately(int days) {
        return days == 1 ? " (letzter Tag)" : " (letzte " + days + " Tage)";
    }

    private static String patterns(PatternSeen seen) {
        if (!seen.kinds().isEmpty() && seen.kinds().size() <= 4) {
            return seen.kinds().stream().map(PatternKind::label).collect(Collectors.joining(" oder "));
        }
        String which = seen.kinds().isEmpty() ? "Muster"
                : seen.kinds().stream().allMatch(kind -> kind.category() == PatternCategory.CHART) ? "Chartmuster"
                : seen.kinds().stream().allMatch(kind -> kind.category() == PatternCategory.CANDLE) ? "Kerzenmuster" : "Muster";
        if (seen.direction() == null) return which;
        return switch (seen.direction()) {
            case BULLISH -> which + " für steigende Kurse";
            case BEARISH -> which + " für fallende Kurse";
            case NEUTRAL -> which + " ohne Richtung";
        };
    }

    public static String describe(Operand operand) {
        return switch (operand) {
            case Operand.OfMeasure one -> one.measure().label();
            case Operand.Fixed fixed -> BriefingText.number(fixed.value(), 2);
            case Operand.OfIndicator indicator -> indicator.spec().label() + line(indicator);
        };
    }

    private static String line(Operand.OfIndicator indicator) {
        return switch (indicator.line()) {
            case "" -> "";
            case "signal" -> " Signallinie";
            case "upper" -> " oberes Band";
            case "lower" -> " unteres Band";
            case "middle" -> " Mitte";
            case "histogram" -> " Histogramm";
            default -> " " + indicator.line();
        };
    }

    /** A number on the right side reads with the unit of the left one. */
    private static String described(Operand left, Operand right) {
        if (right instanceof Operand.Fixed fixed) return value(left, fixed.value(), "");
        return describe(right);
    }

    /** A value of this operand as people read it, e.g. "−4,2 %", "2,5-mal", "312 Mrd. $" or "38". */
    public static String value(Operand operand, double value, String currency) {
        if (operand instanceof Operand.OfMeasure one) return value(one.measure(), value, currency);
        if (Double.isNaN(value)) return "unbekannt";
        // Averages and bands are prices, oscillators are plain numbers.
        boolean price = operand instanceof Operand.OfIndicator indicator && indicator.spec().type().placement() == IndicatorPlacement.OVERLAY;
        return price ? BriefingText.price(BigDecimal.valueOf(value), currency) : BriefingText.number(value, Math.abs(value) >= 10 ? 0 : 2);
    }

    public static String value(Measure measure, double value, String currency) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return "unbekannt";
        return switch (measure.unit()) {
            case PRICE -> BriefingText.price(BigDecimal.valueOf(value), currency);
            case PERCENT -> measure.signed() ? BriefingText.signed(value) : BriefingText.percent(value);
            case POINTS -> BriefingText.signed(value).replace(" %", Math.abs(value) == 1 ? " Punkt" : " Punkte");
            case TIMES -> BriefingText.number(value, 1) + "-mal";
            case NUMBER -> BriefingText.number(value, Math.abs(value) >= 100 ? 0 : 1);
            case DAYS -> BriefingText.number(value, 0) + (Math.round(value) == 1 ? " Tag" : " Tage");
            case COUNT -> BriefingText.money(BigDecimal.valueOf(Math.rint(value)), "Stück");
            case MILLIONS -> BriefingText.money(BigDecimal.valueOf(value * 1e6), currency);
            case BILLIONS -> BriefingText.money(BigDecimal.valueOf(value * 1e9), currency);
        };
    }
}
