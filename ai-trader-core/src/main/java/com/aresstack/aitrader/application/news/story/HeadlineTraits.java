package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.briefing.NewsRanking;

import java.util.Set;

/**
 * What a headline says by its words alone.
 *
 * @param words     its telling words in a plain form, for comparing it with others
 * @param topic     what it reports about a company; null when its words name nothing of the kind
 * @param rumour    true when it passes on what somebody is said to know or plan
 * @param mandatory true for a notice the company had to publish at once
 * @param routine   true for overviews, chart commentary, product advertising and routine notices
 * @param market    true for a report about the whole market, which names companies only as examples
 * @param companies ISINs of the companies it names
 * @param themes    themes of the world situation it belongs to, e.g. "Zinsen"
 * @param events    the running events it belongs to with the way it says they go, e.g. "ezb BACK" for a rate that was cut;
 *                  without those where a day brings many separate incidents
 * @param decided   true when it says which way such an event is going
 * @param countries ISO codes of the countries it names
 */
public record HeadlineTraits(Set<String> words, NewsRanking.Topic topic, boolean rumour, boolean mandatory, boolean routine, boolean market,
                             Set<String> companies, Set<String> themes, Set<String> events, boolean decided, Set<String> countries) {
    public HeadlineTraits {
        words = Set.copyOf(words);
        events = Set.copyOf(events);
        companies = java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<>(companies));
        themes = java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<>(themes));
        countries = java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<>(countries));
    }

    /** How much of what two headlines say is the same, from 0 to 1; 0 when one of them has too few words to tell. */
    public double likeness(HeadlineTraits other) {
        if (words.size() < 3 || other.words.size() < 3) return 0;
        int common = common(other);
        return (double) common / (words.size() + other.words.size() - common);
    }

    /** The number of telling words two headlines share. */
    public int common(HeadlineTraits other) {
        Set<String> few = words.size() <= other.words.size() ? words : other.words;
        Set<String> many = few == words ? other.words : words;
        int common = 0;
        for (String word : few) if (many.contains(word)) common++;
        return common;
    }
}
