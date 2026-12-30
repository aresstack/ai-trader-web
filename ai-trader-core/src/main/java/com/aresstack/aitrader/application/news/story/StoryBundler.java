package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.briefing.NewsRanking.Topic;
import com.aresstack.aitrader.application.impact.Company;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Puts the reports about the same event together. Two reports are about the same event when, within the same half day,
 * <ol>
 *   <li>their titles say mostly the same, in the language they were written in or in German,</li>
 *   <li>or they report the same kind of thing about the same company: its figures, a takeover, a change at the top.
 *       A price move belongs to the event of that company that explains it,</li>
 *   <li>or they report the same turn of a running event within a few hours: the ECB cuts its rate, whoever writes it.</li>
 * </ol>
 * Orders and lawsuits of one company are only the same when the titles share more than its name, because a company can
 * have two of them on one day. Reports that name different companies never are.
 */
final class StoryBundler {
    /** How long after its first report others still belong to a story. */
    static final Duration WINDOW = Duration.ofHours(14);
    private static final Duration TURN = Duration.ofHours(4);
    private static final double ALIKE = 0.6;
    /** The same publisher repeats its own phrases, so its titles have to match more closely. */
    private static final double REPEATED = 0.85;

    /** A report with what its title says; {@code german} is null while there is no German version of it. */
    static final class Item {
        final NewsReport report;
        final HeadlineTraits traits;
        final HeadlineTraits german;
        /** Companies it is about: those it names, or the one or two the broker tagged it with. */
        final Set<String> companies;
        private final Set<String> publishers = new HashSet<>();
        private Group group;

        Item(NewsReport report, HeadlineTraits traits, HeadlineTraits german, Set<String> companies) {
            this.report = report;
            this.traits = traits;
            this.german = german;
            this.companies = companies;
            for (NewsReport.Carrier carrier : report.carriers()) publishers.add(carrier.publisher().toLowerCase(java.util.Locale.ROOT));
        }

        Topic topic() {
            return traits.topic() != null || german == null ? traits.topic() : german.topic();
        }

        private double likeness(Item other) {
            double best = traits.likeness(other.traits);
            if (german != null || other.german != null) {
                best = Math.max(best, (german == null ? traits : german).likeness(other.german == null ? other.traits : other.german));
            }
            return best;
        }

        private Set<String> words() {
            if (german == null) return traits.words();
            Set<String> all = new HashSet<>(traits.words());
            all.addAll(german.words());
            return all;
        }
    }

    /** The reports of one story, earliest first. */
    static final class Group {
        final List<Item> items = new ArrayList<>();
        final Set<String> companies = new HashSet<>();

        private Instant start() {
            return items.getFirst().report.time();
        }

        private void add(Item item) {
            items.add(item);
            companies.addAll(item.companies);
            item.group = this;
        }

        private boolean reports(String family) {
            return items.stream().anyMatch(item -> family(item.topic()).equals(family));
        }

        /** Something happened, not only that the price moved or an analyst said something. */
        private boolean eventful() {
            return items.stream().map(item -> family(item.topic())).anyMatch(family -> !family.isEmpty() && !family.equals("MOVE") && !family.equals("ADVICE"));
        }
    }

    private final HeadlineReader reader;
    private final Map<String, List<Item>> byWord = new HashMap<>();
    private final Map<String, List<Group>> byCompany = new HashMap<>();
    private final Map<String, Group> byTurn = new HashMap<>();
    private final Map<String, Set<String>> nameWords = new HashMap<>();
    private final List<Group> groups = new ArrayList<>();

    private StoryBundler(HeadlineReader reader) {
        this.reader = reader;
    }

    static List<Group> bundle(Collection<Item> items, HeadlineReader reader) {
        List<Item> ordered = new ArrayList<>(items);
        ordered.sort(Comparator.comparing((Item item) -> item.report.time()).thenComparing(item -> item.report.id()));
        StoryBundler bundler = new StoryBundler(reader);
        ordered.forEach(bundler::place);
        return bundler.groups;
    }

    private void place(Item item) {
        Group group = alike(item);
        if (group == null) group = sameCompany(item);
        if (group == null) group = sameTurn(item);
        if (group == null) groups.add(group = new Group());
        Set<String> before = Set.copyOf(group.companies);
        group.add(item);
        for (String word : item.words()) byWord.computeIfAbsent(word, key -> new ArrayList<>()).add(item);
        for (String company : group.companies) {
            if (!before.contains(company)) byCompany.computeIfAbsent(company, key -> new ArrayList<>()).add(group);
        }
        if (item.traits.market()) return;
        Group placed = group;
        for (String turn : item.traits.events()) byTurn.merge(turn, placed, (known, now) -> within(known.start(), item, TURN) ? known : now);
    }

    private static boolean within(Instant start, Item item, Duration window) {
        return Duration.between(start, item.report.time()).compareTo(window) <= 0;
    }

    /** The story of the report whose title is closest, when it is close enough. */
    private Group alike(Item item) {
        Map<Item, Integer> shared = new HashMap<>();
        for (String word : item.words()) {
            List<Item> with = byWord.getOrDefault(word, List.of());
            // Newest last: the first one out of the window ends the search.
            for (int i = with.size() - 1; i >= 0 && within(with.get(i).report.time(), item, WINDOW); i--) shared.merge(with.get(i), 1, Integer::sum);
        }
        Group best = null;
        double closest = 0;
        for (Map.Entry<Item, Integer> entry : shared.entrySet()) {
            Item other = entry.getKey();
            if (entry.getValue() < 2 || !within(other.group.start(), item, WINDOW)) continue;
            boolean related = !Collections.disjoint(item.companies, other.companies);
            if (!related && !item.companies.isEmpty() && !other.companies.isEmpty()) continue;
            double likeness = item.likeness(other);
            boolean same = related || Collections.disjoint(item.publishers, other.publishers);
            if (likeness < (same ? ALIKE : REPEATED) || likeness <= closest) continue;
            closest = likeness;
            best = other.group;
        }
        return best;
    }

    private Group sameCompany(Item item) {
        Topic topic = item.topic();
        if (topic == null || item.traits.market() || item.traits.routine() || item.companies.isEmpty() || item.companies.size() > 2) return null;
        String family = family(topic);
        for (String company : item.companies) {
            List<Group> known = byCompany.getOrDefault(company, List.of());
            for (int i = known.size() - 1; i >= 0; i--) {
                Group group = known.get(i);
                if (!within(group.start(), item, WINDOW)) break;
                if (group.companies.size() > 2 || group.items.stream().allMatch(other -> other.traits.market() || other.traits.routine())) continue;
                if (!family.equals("TAKEOVER") && (group.companies.size() > 1 || item.companies.size() > 1) && !group.companies.equals(item.companies)) continue;
                if (sameEvent(group, item, family)) return group;
            }
        }
        return null;
    }

    private boolean sameEvent(Group group, Item item, String family) {
        if (family.equals("MOVE")) return group.eventful() || group.reports("MOVE");
        if (group.reports(family)) return !family.equals("ORDER") && !family.equals("LEGAL") || sharesMoreThanNames(group, item);
        // The price moved first and the reason followed.
        return !family.equals("ADVICE") && !group.eventful() && group.reports("MOVE");
    }

    private boolean sharesMoreThanNames(Group group, Item item) {
        Set<String> names = new HashSet<>();
        for (String company : item.companies) names.addAll(nameWords(company));
        for (Item other : group.items) {
            Set<String> common = new HashSet<>(item.words());
            common.retainAll(other.words());
            common.removeAll(names);
            if (common.size() >= 2) return true;
        }
        return false;
    }

    private Set<String> nameWords(String isin) {
        return nameWords.computeIfAbsent(isin, key -> HeadlineReader.words(reader.companies().find(key).map(Company::name).orElse("")));
    }

    private Group sameTurn(Item item) {
        if (item.traits.market() || !item.companies.isEmpty()) return null;
        for (String turn : item.traits.events()) {
            Group group = byTurn.get(turn);
            if (group != null && within(group.start(), item, TURN)) return group;
        }
        return null;
    }

    /** Topics that belong to one event: a company tells its figures and what it expects together. */
    static String family(Topic topic) {
        if (topic == null) return "";
        return topic == Topic.FORECAST || topic == Topic.RESULTS ? "FIGURES" : topic.name();
    }
}
