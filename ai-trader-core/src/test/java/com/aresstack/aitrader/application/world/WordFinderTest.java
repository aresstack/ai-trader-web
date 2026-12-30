package com.aresstack.aitrader.application.world;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WordFinderTest {
    private final WordFinder finder = new WordFinder();

    private List<Integer> found(String headline) {
        return finder.find(headline).stream().map(WordFinder.Hit::term).toList();
    }

    @Test
    void findsWholeWordsPhrasesAndBeginnings() {
        int tariff = finder.add("tariff");
        int chips = finder.add("halbleiter*");
        int bank = finder.add("central bank");

        assertEquals(List.of(tariff), found("New tariffs announced"));
        assertEquals(List.of(chips), found("Halbleiterzölle: EU droht"));
        assertEquals(List.of(bank), found("Turkey's central bank cuts"));
        assertTrue(found("The tariffication of data").isEmpty(), "a word inside another one is another word");
        assertTrue(found("Bank in central London").isEmpty(), "a phrase needs its order");
    }

    @Test
    void anExactTermKeepsItsCapitals() {
        int apple = finder.add("=Apple");

        assertEquals(List.of(apple), found("Apple shares rise"));
        assertTrue(found("An apple a day").isEmpty());
    }

    @Test
    void theDistanceTellsWhichWordStandsNearer() {
        int election = finder.add("election");
        int iraq = finder.add("Iraq");
        int iran = finder.add("Iran");
        List<WordFinder.Hit> hits = finder.find("US warns Iran before the election in Iraq");

        WordFinder.Hit vote = hits.stream().filter(hit -> hit.term() == election).findFirst().orElseThrow();
        WordFinder.Hit near = hits.stream().filter(hit -> hit.term() == iraq).findFirst().orElseThrow();
        WordFinder.Hit far = hits.stream().filter(hit -> hit.term() == iran).findFirst().orElseThrow();
        assertTrue(vote.distance(near) < vote.distance(far));
    }
}
