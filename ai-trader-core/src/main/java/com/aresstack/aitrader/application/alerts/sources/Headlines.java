package com.aresstack.aitrader.application.alerts.sources;

import com.aresstack.aitrader.application.alerts.AlertSource;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertSpeech;
import com.aresstack.aitrader.domain.alerts.Happening;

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
import java.util.function.UnaryOperator;

/**
 * Headlines for the alarms that wait for one. For a warrant the news about its underlying count, because that is
 * what moves it.
 */
public final class Headlines implements AlertSource {
    /** The program's news. */
    @FunctionalInterface
    public interface Feed {
        /**
         * The headlines published since then, about one security or, with null, about anything. May block.
         *
         * @throws RuntimeException when no source answers
         */
        List<NewsHeadline> since(Instant since, Instrument about);
    }

    /** A headline older than this is no news any more, however late it is delivered. */
    private static final Duration OLD = Duration.ofDays(2);
    /** Names shorter than this stand in too many headlines by chance. */
    private static final int NAME = 3;
    /** Every single one of a list is asked for up to this number; the free sources answer only so many questions a day. */
    private static final int EACH = 8;

    private final Feed feed;
    private final UnaryOperator<Instrument> subject;
    private final java.time.Clock clock;

    /** @param subject the security whose news count: the underlying of a product, else the very one */
    public Headlines(Feed feed, UnaryOperator<Instrument> subject, java.time.Clock clock) {
        this.feed = Objects.requireNonNull(feed, "feed");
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
        boolean anything = false;
        for (Alert alert : waiting) {
            if (alert.instrument() == null) {
                anything = true;
                continue;
            }
            Instrument about = subject.apply(alert.instrument());
            (alert.partOf().isEmpty() ? subjects : listed).putIfAbsent(about.id(), about);
            followers.computeIfAbsent(about.id(), id -> new HashSet<>()).addAll(Happening.keysOf(alert.instrument()));
        }
        listed.keySet().removeAll(subjects.keySet());
        if (listed.size() <= EACH) {
            subjects.putAll(listed);
            listed.clear();
        }
        Map<String, Happening> found = new LinkedHashMap<>();
        for (Instrument about : subjects.values()) {
            for (NewsHeadline headline : feed.since(since, about)) add(found, headline, concerns(headline, about) ? followers.get(about.id()) : Set.of(), since);
        }
        if (anything || !listed.isEmpty()) {
            for (NewsHeadline headline : feed.since(since, null)) {
                Set<String> theirs = new HashSet<>();
                for (Instrument about : listed.values()) if (concerns(headline, about)) theirs.addAll(followers.get(about.id()));
                add(found, headline, theirs, since);
            }
        }
        List<Happening> sorted = new ArrayList<>(found.values());
        sorted.sort(Comparator.comparing(Happening::time, Comparator.nullsFirst(Comparator.naturalOrder())));
        return sorted;
    }

    private static boolean concerns(NewsHeadline headline, Instrument about) {
        return headline.mentions(about.id()) || names(headline.headline(), AlertSpeech.name(about.name()));
    }

    private static void add(Map<String, Happening> found, NewsHeadline headline, Set<String> about, Instant since) {
        if (headline.headline() == null || headline.time() != null && headline.time().isBefore(since)) return;
        String id = headline.id() == null || headline.id().isBlank() ? headline.headline() : headline.id();
        Happening known = found.get(id);
        Set<String> all = new HashSet<>(about);
        if (known != null) all.addAll(known.about());
        found.put(id, new Happening(Happening.NEWS, id, headline.time(), headline.headline(), headline.source(), all));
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
