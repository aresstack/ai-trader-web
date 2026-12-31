package com.aresstack.aitrader.application.news.reaction;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.news.story.StoryTimes;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** What a price made of a report, in the words a reader sees. */
public final class ReactionText {
    public static final String HOUR = "1. Stunde", DAY = "1. Tag", SINCE = "Seitdem";
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY),
            WEEKDAY = DateTimeFormatter.ofPattern("EEEE, HH:mm", Locale.GERMANY), DATE = DateTimeFormatter.ofPattern("d. MMMM, HH:mm", Locale.GERMANY);

    private ReactionText() {
    }

    /** A move with its sign, e.g. "−3,7 %"; empty for one nobody can tell. */
    public static String move(Double percent) {
        return percent == null ? "" : BriefingText.signed(percent);
    }

    /** Which way a move goes as it is written: 1 for up, −1 for down, 0 for "0 %" and for one nobody can tell. */
    public static int direction(Double percent) {
        String text = move(percent);
        return text.startsWith("+") ? 1 : text.startsWith("−") ? -1 : 0;
    }

    /** The moves one after the other, e.g. "1. Stunde: −2,1 %", "Seitdem: −3,7 %"; where nobody has traded since, when trading goes on. */
    public static List<String> moves(PriceReaction reaction, Instant now, ZoneId zone) {
        if (!reaction.traded()) return List.of(opens(reaction, now, zone));
        List<String> lines = new ArrayList<>();
        if (reaction.hour() != null) lines.add(HOUR + ": " + move(reaction.hour()));
        if (reaction.day() != null) lines.add(DAY + ": " + move(reaction.day()));
        lines.add(SINCE + ": " + move(reaction.since()));
        return lines;
    }

    /** The one move that says most, inside a sentence: "Kurs am ersten Tag danach −3,7 %", while that day runs "Kurs seitdem −3,7 %"; empty as long as nobody has traded. */
    public static Optional<String> first(PriceReaction reaction) {
        return Optional.ofNullable(reaction.first()).map(percent -> (reaction.day() != null ? "Kurs am ersten Tag danach " : "Kurs seitdem ") + move(percent));
    }

    /** Why there is no move yet: "Handel ab 15:30", "Handel ab morgen, 09:00"; without known hours "Noch kein Handel". */
    public static String opens(PriceReaction reaction, Instant now, ZoneId zone) {
        if (reaction.opens() == null || !reaction.opens().isAfter(now)) return "Noch kein Handel";
        ZonedDateTime opens = reaction.opens().atZone(zone);
        long days = ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), opens.toLocalDate());
        return "Handel ab " + (days == 0 ? CLOCK.format(opens) : days == 1 ? "morgen, " + CLOCK.format(opens) : (days < 7 ? WEEKDAY : DATE).format(opens));
    }

    /** Where and when the newest price was made: "Xetra, 14:32", "Xetra, Di 17:35". */
    public static String place(PriceReaction reaction, Instant now, ZoneId zone) {
        return reaction.listing().venue() + ", " + StoryTimes.brief(reaction.at(), NewsTimePrecision.EXACT, now, zone);
    }
}
