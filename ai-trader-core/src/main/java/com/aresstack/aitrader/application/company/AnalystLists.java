package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.InfoSection;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BinaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lists of analysts' calls that carry the call in a headline: a day, sometimes a sign, the headline and the house.
 * Every row becomes one rating with its fields apart. Also completes snapshots that were stored before such a list
 * could be read, because they kept it word for word.
 */
public final class AnalystLists {
    /** How a table shows an arrow without words. */
    public static final String UP = "▲", LEVEL = "►", DOWN = "▼";
    private static final Pattern DAY = Pattern.compile("(?<!\\d)(\\d{2})\\.(\\d{2})\\.(\\d{4}|\\d{2})(?!\\d)");
    private static final Pattern CLOCK = Pattern.compile("(?<!\\d)([01]?\\d|2[0-3]):([0-5]\\d)(?::[0-5]\\d)?(?!\\d)");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("ddMMyyyy");
    private static final String[] TITLES = {"titel", "schlagzeile", "überschrift", "meldung"};

    private AnalystLists() {
    }

    /** True for a table whose rows are headlines of calls; the columns are known by their names. */
    public static boolean headlines(InfoSection table) {
        List<String> columns = lower(table.columns());
        return column(columns, TITLES) >= 0 && (column(columns, "quelle", "haus", "institut") >= 0 || column(columns, "datum", "tag") >= 0);
    }

    /** The headlines of a list from top to bottom, one for every rating that {@link #ratings} makes of it. */
    public static List<String> titles(InfoSection table) {
        int title = column(lower(table.columns()), TITLES);
        return title < 0 ? List.of() : table.rows().stream().map(row -> cell(row, title)).filter(text -> !text.isBlank()).toList();
    }

    /**
     * The calls of a list of headlines.
     *
     * @param links     the address behind a headline of a day, both as the table writes them; empty when there is none
     * @param consensus the provider's own count, which tells what a sign in the list means; may be null
     */
    public static List<AnalystRating> ratings(InfoSection table, BinaryOperator<String> links, AnalystConsensus consensus) {
        if (!headlines(table)) return List.of();
        List<String> columns = lower(table.columns());
        int title = column(columns, TITLES);
        int day = column(columns, "datum", "tag");
        int house = column(columns, "quelle", "haus", "institut");
        int sign = column(columns, "trend", "tendenz", "signal");
        List<AnalystRating> ratings = new ArrayList<>();
        List<String> signs = new ArrayList<>();
        boolean known = false;
        for (List<String> row : table.rows()) {
            String headline = cell(row, title);
            if (headline.isBlank()) continue;
            String when = cell(row, day);
            AnalystRating rating = AnalystWords.rating(headline, cell(row, house), day(when), clock(when), links.apply(headline, when));
            known |= rating.recommendation() != Recommendation.OTHER || rating.targetPrice() != null;
            ratings.add(rating);
            signs.add(cell(row, sign));
        }
        // A list of other news has the same columns.
        if (!known) return List.of();
        return advice(signs, ratings, consensus) ? signed(ratings, signs) : ratings;
    }

    public static List<AnalystRating> ratings(InfoSection table) {
        return ratings(table, (headline, when) -> "", null);
    }

    /**
     * The signs stand for the advice itself, buy, hold and sell, and not for its change. They count when they add up
     * to the provider's own count, or when no headline contradicts them; otherwise the page names its signs in
     * another way than expected, and none of them is used.
     */
    private static boolean advice(List<String> signs, List<AnalystRating> ratings, AnalystConsensus consensus) {
        int up = (int) signs.stream().filter(UP::equals).count();
        int level = (int) signs.stream().filter(LEVEL::equals).count();
        int down = (int) signs.stream().filter(DOWN::equals).count();
        if (up + level + down == 0) return false;
        if (consensus != null && up == consensus.buy() && level == consensus.hold() && down == consensus.sell()) return true;
        for (int i = 0; i < ratings.size(); i++) {
            Recommendation shown = meaning(signs.get(i));
            Recommendation said = ratings.get(i).recommendation();
            if (shown != Recommendation.OTHER && said != Recommendation.OTHER && shown != said) return false;
        }
        return true;
    }

    /** Rows whose headline names no advice get the one their sign stands for. */
    private static List<AnalystRating> signed(List<AnalystRating> ratings, List<String> signs) {
        List<AnalystRating> complete = new ArrayList<>();
        for (int i = 0; i < ratings.size(); i++) {
            AnalystRating rating = ratings.get(i);
            Recommendation shown = meaning(signs.get(i));
            complete.add(rating.recommendation() != Recommendation.OTHER || shown == Recommendation.OTHER ? rating
                    : new AnalystRating(rating.house(), rating.date(), shown, shown.label(), rating.previous(), rating.targetPrice(), rating.currency(), rating.note(),
                    rating.ratingTrend(), rating.previousTarget(), rating.targetTrend(), rating.time(), rating.link()));
        }
        return complete;
    }

    private static Recommendation meaning(String sign) {
        return switch (sign) {
            case UP -> Recommendation.BUY;
            case LEVEL -> Recommendation.HOLD;
            case DOWN -> Recommendation.SELL;
            default -> Recommendation.OTHER;
        };
    }

    /** A snapshot that kept its list word for word, with the calls of that list; every other one as it is. */
    public static AnalystOpinions completed(AnalystOpinions snapshot) {
        if (!snapshot.available() || !snapshot.ratings().isEmpty()) return snapshot;
        for (InfoSection section : snapshot.sections()) {
            List<AnalystRating> ratings = ratings(section, (headline, when) -> "", snapshot.providerConsensus());
            if (ratings.isEmpty()) continue;
            // What stood around the list on the page says nothing about the share.
            return new AnalystOpinions(snapshot.isin(), snapshot.name(), snapshot.collectedAt(), snapshot.source(), snapshot.sourceUrl(), snapshot.availability(),
                    snapshot.authenticated(), snapshot.providerConsensus(), ratings, List.of(), snapshot.error());
        }
        return snapshot;
    }

    /** The calls with what the reports somebody opened add to them, such as the old price targets. */
    public static AnalystOpinions completed(AnalystOpinions snapshot, List<AnalystReport> reports) {
        if (reports.isEmpty() || snapshot.ratings().isEmpty()) return snapshot;
        List<AnalystRating> ratings = snapshot.ratings().stream().map(rating -> reports.stream().filter(report -> report.of(rating)).findFirst()
                .map(report -> AnalystWords.completed(rating, report.text())).orElse(rating)).toList();
        return ratings.equals(snapshot.ratings()) ? snapshot : new AnalystOpinions(snapshot.isin(), snapshot.name(), snapshot.collectedAt(), snapshot.source(),
                snapshot.sourceUrl(), snapshot.availability(), snapshot.authenticated(), snapshot.providerConsensus(), ratings, snapshot.sections(), snapshot.error());
    }

    // ── Cells ──────────────────────────────────────────────────

    /** The first German date of a cell such as "Mo, 14.12.26 09:51 Uhr"; null without one. */
    public static LocalDate day(String text) {
        Matcher day = DAY.matcher(text == null ? "" : text);
        if (!day.find()) return null;
        try {
            return LocalDate.parse(day.group(1) + day.group(2) + (day.group(3).length() == 2 ? "20" : "") + day.group(3), DATE);
        } catch (DateTimeParseException impossible) {
            return null;
        }
    }

    private static LocalTime clock(String text) {
        Matcher clock = CLOCK.matcher(text == null ? "" : text);
        return clock.find() ? LocalTime.of(Integer.parseInt(clock.group(1)), Integer.parseInt(clock.group(2))) : null;
    }

    private static List<String> lower(List<String> columns) {
        return columns.stream().map(column -> column.toLowerCase(Locale.GERMAN)).toList();
    }

    /** The column that carries one of the words, the first word counting most; -1 without one. */
    private static int column(List<String> columns, String... words) {
        for (String word : words) {
            for (int i = 0; i < columns.size(); i++) if (columns.get(i).contains(word)) return i;
        }
        return -1;
    }

    private static String cell(List<String> row, int index) {
        return index >= 0 && index < row.size() ? row.get(index).strip() : "";
    }
}
