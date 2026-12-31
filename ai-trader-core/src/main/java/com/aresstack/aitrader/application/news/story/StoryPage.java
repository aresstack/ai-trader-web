package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
import com.aresstack.aitrader.application.news.story.StoryFilter.Scope;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a news window shows, in the order it is read: stories in sections, each with a caption. "Wichtiges" begins with
 * what came in since the user last looked. "Alles", "Meine Werte" and "Abos" go by day. "Dieser Wert" shows what is
 * about the security itself, then what only mentions it, and below that what else matters, so the window of a security
 * nobody writes about still tells something. A search finds everything: the hits among the news the window shows come
 * first, the others below them, each the newest first; with a caption for every day most captions would have one hit.
 *
 * <p>Narrowed to a place or a line of business, "Wichtiges" goes on with everything else about it: of most countries
 * little is important, and whoever chose one wants to know what there is. A security has its own news wherever the
 * windows beside it are narrowed to.
 */
public record StoryPage(List<Section> sections) {
    /** What else matters stays a glance beside the security the window is about. */
    static final int BESIDES = 25;
    /** Above the hits of a search outside of what the window shows, with and without any inside. */
    static final String FURTHER = "Weitere Treffer", ELSEWHERE = "Treffer in allen Nachrichten";
    /** Above what is not important about a place or a line of business, with and without anything that is. */
    static final String MORE = "Weitere Meldungen", ONLY = "Gerade nichts Wichtiges. Alle Meldungen";

    /**
     * @param caption empty where the section needs none
     * @param fresh   true for what came in since the user last looked
     * @param dated   true when the caption tells the day, so a row needs the time of day only
     * @param aside   true for what does not answer what the window was asked for and only stands below it
     */
    public record Section(String caption, boolean fresh, boolean dated, boolean aside, List<NewsStory> stories) {
        public Section {
            stories = List.copyOf(stories);
        }

        Section(String caption, boolean fresh, boolean dated, List<NewsStory> stories) {
            this(caption, fresh, dated, false, stories);
        }
    }

    public StoryPage {
        sections = sections.stream().filter(section -> !section.stories().isEmpty()).toList();
    }

    /** The page of these stories, found by what is written in them alone. */
    public static StoryPage of(Collection<NewsStory> stories, StoryFilter filter, Focus focus, NewsLook look, NewsInGerman german, Instant now, ZoneId zone) {
        return of(stories, filter, focus, look, StoryText.written(german), now, zone);
    }

    /** @param said what a story can be found by */
    public static StoryPage of(Collection<NewsStory> stories, StoryFilter filter, Focus focus, NewsLook look, StoryText said, Instant now, ZoneId zone) {
        boolean security = filter.scope() == Scope.THIS && focus.set();
        boolean searching = !said.words(filter.text()).none();
        boolean narrowed = !security && !filter.market().whole();
        // Without a security in the window there is nothing to narrow to; what matters is the better answer than everything.
        Scope scope = filter.scope() == Scope.THIS && !security ? Scope.IMPORTANT : filter.scope();
        // About a place the window shows more than what matters, and so do the hits.
        if (searching && narrowed && scope == Scope.IMPORTANT) scope = Scope.ALL;
        StoryFilter asked = security ? filter.with(MarketPart.WHOLE) : filter.with(scope);
        List<NewsStory> found = asked.apply(stories, focus, said, now, zone);
        List<Section> sections = new ArrayList<>(security ? security(found, focus) : searching ? List.of(new Section(hits(scope, filter.market()), false, false, found))
                : scope == Scope.IMPORTANT ? byLook(found, look, now, zone) : byDay(found, now, zone));
        if (searching) {
            StoryFilter everything = asked.with(Scope.ALL).with(MarketPart.WHOLE);
            List<NewsStory> others = everything.equals(asked) ? List.of() : without(found, everything.apply(stories, focus, said, now, zone));
            sections.add(new Section(found.isEmpty() ? ELSEWHERE : FURTHER, false, false, others));
        } else if (security) {
            List<NewsStory> others = without(found, asked.with(Scope.IMPORTANT).apply(stories, focus, said, now, zone));
            sections.add(new Section(found.isEmpty() ? "Keine Meldung zu " + called(focus) + ". Sonst wichtig" : "Außerdem wichtig", false, false, true,
                    others.subList(0, Math.min(BESIDES, others.size()))));
        } else if (narrowed && scope == Scope.IMPORTANT) {
            sections.add(new Section(found.isEmpty() ? ONLY : MORE, false, false, without(found, asked.with(Scope.ALL).apply(stories, focus, said, now, zone))));
        }
        return new StoryPage(sections);
    }

    /** What the hits among the news of the window are called. */
    private static String hits(Scope scope, MarketPart market) {
        return switch (scope) {
            case IMPORTANT -> "Wichtige Treffer";
            case MINE -> "Treffer zu deinen Werten";
            case FOLLOWED -> "Treffer in deinen Abos";
            case ALL, THIS -> market.whole() ? "" : "Treffer zu „" + market.scope().name() + "“";
        };
    }

    private static List<NewsStory> without(List<NewsStory> shown, List<NewsStory> stories) {
        Set<NewsStory> known = Collections.newSetFromMap(new IdentityHashMap<>());
        known.addAll(shown);
        return stories.stream().filter(story -> !known.contains(story)).toList();
    }

    private static List<Section> security(List<NewsStory> found, Focus focus) {
        // The news of an index are those of its market; they do not mention it.
        String besides = !focus.country().isEmpty() ? "Aus diesem Markt" : "Erwähnt " + (focus.label().isEmpty() ? "diesen Wert" : focus.label());
        return List.of(new Section("Direkt zu " + called(focus), false, false, found.stream().filter(focus::isAbout).toList()),
                new Section(besides, false, false, found.stream().filter(story -> !focus.isAbout(story)).toList()));
    }

    private static String called(Focus focus) {
        return focus.label().isEmpty() ? "diesem Wert" : focus.label();
    }

    private static List<Section> byLook(List<NewsStory> found, NewsLook look, Instant now, ZoneId zone) {
        if (look.since().isEmpty()) return List.of(new Section("", false, false, found));
        List<NewsStory> arrived = found.stream().filter(look::arrived).toList();
        if (arrived.isEmpty()) return List.of(new Section("", false, false, found));
        return List.of(new Section(StoryTimes.since(look.since().get(), now, zone), true, false, arrived),
                new Section("Davor", false, false, found.stream().filter(story -> !look.arrived(story)).toList()));
    }

    private static List<Section> byDay(List<NewsStory> found, Instant now, ZoneId zone) {
        LocalDate today = now.atZone(zone).toLocalDate();
        Map<LocalDate, List<NewsStory>> days = new LinkedHashMap<>();
        for (NewsStory story : found) days.computeIfAbsent(story.time().atZone(zone).toLocalDate(), day -> new ArrayList<>()).add(story);
        return days.entrySet().stream().map(day -> new Section(StoryTimes.day(day.getKey(), today), false, true, day.getValue())).toList();
    }

    /** Every story in the order of the page. */
    public List<NewsStory> stories() {
        return sections.stream().flatMap(section -> section.stories().stream()).toList();
    }

    /** The stories the window was asked for, without what stands aside. */
    public List<NewsStory> found() {
        return sections.stream().filter(section -> !section.aside()).flatMap(section -> section.stories().stream()).toList();
    }

    public boolean empty() {
        return sections.isEmpty();
    }
}
