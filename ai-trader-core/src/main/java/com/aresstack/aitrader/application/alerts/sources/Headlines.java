package com.aresstack.aitrader.application.alerts.sources;

import com.aresstack.aitrader.application.alerts.AlertSource;
import com.aresstack.aitrader.application.news.NewsMerger;
import com.aresstack.aitrader.application.news.SecurityNews;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertSpeech;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.news.NewsEntry;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Headlines for the alarms that wait for one, taken from the news of the program that the news window shows. For a
 * warrant the news about its underlying count, because that is what moves it.
 */
public final class Headlines implements AlertSource {
    /** A headline older than this is no news any more, however late it is delivered. */
    private static final Duration OLD = Duration.ofDays(2);
    /** Names shorter than this stand in too many headlines by chance. */
    private static final int NAME = 3;
    /** Every single one of a list is asked for up to this number; the free sources answer only so many questions a day. */
    private static final int EACH = 8;
    /** Whoever waits for a headline wants the sources read now, unless that has just been done for somebody else. */
    private static final Duration JUST_READ = Duration.ofSeconds(30);

    private final Supplier<SecurityNews> news;
    private final UnaryOperator<Instrument> subject;
    private final java.time.Clock clock;

    /** @param subject the security whose news count: the underlying of a product, else the very one */
    public Headlines(Supplier<SecurityNews> news, UnaryOperator<Instrument> subject, java.time.Clock clock) {
        this.news = Objects.requireNonNull(news, "news");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override public String name() {
        return Happening.NEWS;
    }

    /** The slower sources keep their own pace behind this; the broker's headlines come at once. */
    @Override public Duration every() {
        return Duration.ofMinutes(3);
    }

    @Override public List<Happening> read(List<Alert> waiting) {
        Instant since = clock.instant().minus(OLD);
        // Whoever follows the same share asks once, whether with the share or with a warrant on it.
        Map<String, Instrument> subjects = new LinkedHashMap<>(), listed = new LinkedHashMap<>();
        Map<String, Set<String>> followers = new LinkedHashMap<>();
        for (Alert alert : waiting) {
            if (alert.instrument() == null) continue;
            Instrument about = subject.apply(alert.instrument());
            (alert.partOf().isEmpty() ? subjects : listed).putIfAbsent(about.id(), about);
            followers.computeIfAbsent(about.id(), id -> new HashSet<>()).addAll(Happening.keysOf(alert.instrument()));
        }
        listed.keySet().removeAll(subjects.keySet());
        SecurityNews known = news.get();
        // What there is about a single one stands among all the others afterwards.
        Stream.concat(subjects.values().stream(), listed.size() <= EACH ? listed.values().stream() : Stream.empty())
                .forEach(about -> known.read(about, since, SecurityNews.Effort.SCARCE));
        SecurityNews.Found found = known.latest(since, JUST_READ);
        if (!found.reached()) throw new IllegalStateException("Keine Nachrichtenquelle antwortet.");
        subjects.putAll(listed);
        List<Happening> happened = new ArrayList<>();
        for (NewsEntry entry : found.entries()) {
            Set<String> theirs = new HashSet<>();
            for (Instrument about : subjects.values()) if (concerns(entry, about)) theirs.addAll(followers.get(about.id()));
            happened.add(happening(entry, theirs));
        }
        happened.sort(Comparator.comparing(Happening::time));
        return happened;
    }

    private static boolean concerns(NewsEntry entry, Instrument about) {
        return entry.headline().mentions(about.id()) || !about.isin().isBlank() && entry.headline().mentions(about.isin())
                || names(entry.headline().headline(), AlertSpeech.name(about.name()));
    }

    /** One that is found somewhere else as well may get another id by that; it is not told a second time for it. */
    private static Happening happening(NewsEntry entry, Set<String> about) {
        NewsHeadline headline = entry.headline();
        return new Happening(Happening.NEWS, entry.id(), headline.time(), headline.headline(), headline.source(), about,
                Map.of(Happening.ALSO, String.join(" ", NewsMerger.ids(entry))));
    }

    /** Whether the headline calls the company by its name, as a whole word. */
    static boolean names(String headline, String name) {
        String wanted = name.strip().toLowerCase(Locale.ROOT);
        if (headline == null || wanted.length() < NAME) return false;
        String text = headline.toLowerCase(Locale.ROOT);
        for (int at = text.indexOf(wanted); at >= 0; at = text.indexOf(wanted, at + 1)) {
            int end = at + wanted.length();
            boolean begins = at == 0 || !Character.isLetterOrDigit(text.charAt(at - 1));
            // "SAPs" and "SAP-Aktie" are SAP, "Sapporo" is not.
            boolean ends = end == text.length() || !Character.isLetterOrDigit(text.charAt(end))
                    || text.charAt(end) == 's' && (end + 1 == text.length() || !Character.isLetterOrDigit(text.charAt(end + 1)));
            if (begins && ends) return true;
        }
        return false;
    }
}
