package com.aresstack.aitrader.application.news.story;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The words proposed for following what a headline tells. All headlines are invented. */
class StoryTopicTest {
    @Test void theNounsOfAGermanHeadlineAreWhatItIsAbout() {
        assertEquals("Musterland Beispielien Zöllen", StoryTopic.of("Musterland droht Beispielien mit neuen Zöllen auf Halbleiter"));
        assertEquals("Notenbank Leitzins", StoryTopic.of("Notenbank lässt den Leitzins bei 2,0 Prozent"));
        assertEquals("Ölpreise Angriff Tanker", StoryTopic.of("Ölpreise steigen nach Angriff auf Tanker"));
    }

    @Test void whatOnlyFilesAHeadlineIsNoTopic() {
        assertEquals("Mustermotoren Prognose", StoryTopic.of("ROUNDUP: Mustermotoren hebt die Prognose für 2026 an"));
        assertEquals("Zinssenkung Musterland", StoryTopic.of("Aktien Frankfurt Schluss: Anleger hoffen auf eine Zinssenkung in Musterland"));
        // Behind the colon is too little to look for, so what stands before it helps.
        assertEquals("Streik Flughafen", StoryTopic.of("Streik am Flughafen: Was jetzt gilt"));
    }

    @Test void anEnglishHeadlineGivesItsNamesAndLongWords() {
        assertEquals("semiconductors Musterland", StoryTopic.of("New duties hit semiconductors from Musterland"));
        assertEquals("Musterland's Sample Pharma".replace("'s", ""), StoryTopic.of("Musterland's regulator clears “Sample Pharma” drug"));
    }

    @Test void nothingIsProposedWhereNothingWouldHelp() {
        assertEquals("", StoryTopic.of(""));
        assertEquals("", StoryTopic.of(null));
        assertEquals("", StoryTopic.of("Was heute an der Börse wichtig ist"));
    }
}
