package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.HowTo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchoolSearchTest {
    private final SchoolLibrary library = new SchoolLibrary(List.of(), List.of(),
            List.of(term("Omega", "Um wie viel Prozent sich der Schein bewegt.", "Hebel, theoretisch"),
                    term("Basispreis", "Der Preis, zu dem man kaufen darf.", "Strike"),
                    term("Spread", "Abstand zwischen Kauf und Verkauf.", "Spanne", "Geld-Brief-Spanne"),
                    term("Impl. Vola", "Die erwartete Schwankung, wie der Emittent sie ansetzt.", "Implizite Volatilität"),
                    term("Überkauft", "Der Kurs ist schnell gestiegen."),
                    term("Stop-Limit", "Eine Order mit Auslöser und Grenze.", "Stop-Limit-Order")),
            List.of(howTo("stopp-setzen", "Wie setze ich einen Stopp?", "Eine Stop-Order ins Orderfenster eintragen.", "Stop-Loss", "Verlust begrenzen"),
                    howTo("chart-oeffnen", "Wie öffne ich einen Chart?", "Oben ins Suchfeld tippen.", "Kursverlauf ansehen"),
                    howTo("alarm-setzen", "Wie lasse ich mich bei einem Kurs benachrichtigen?", "Rechtsklick in den Chart.", "Alarm setzen", "Kursalarm"),
                    howTo("limit", "Wie kaufe ich zu einem festen Preis?", "Mit einer Limit-Order.", "Limit setzen")),
            List.of());
    private final SchoolSearch search = new SchoolSearch(library);

    @Test void findsATermByItsBeginningItsOtherNameAndDespiteASlip() {
        assertEquals("Omega", search.terms("ome").getFirst().term());
        assertEquals("Basispreis", search.terms("strike").getFirst().term());
        assertEquals("Basispreis", search.terms("Basipreis").getFirst().term(), "a letter is missing");
        assertEquals("Basispreis", search.terms("basispreise").getFirst().term(), "in the plural");
        assertEquals("Spread", search.terms("Spanne").getFirst().term());
        assertEquals("Impl. Vola", search.terms("implizite volatilitaet").getFirst().term(), "umlaut written out");
        assertEquals("Überkauft", search.terms("ueberkauft").getFirst().term());
        assertTrue(search.terms("xylophon").isEmpty());
    }

    @Test void anEmptyFieldShowsTheWholeGlossaryInGermanOrder() {
        assertEquals(List.of("Basispreis", "Impl. Vola", "Omega", "Spread", "Stop-Limit", "Überkauft"),
                search.terms("  ").stream().map(GlossaryTerm::term).toList());
    }

    @Test void answersAQuestionInTheUsersOwnWords() {
        assertEquals("stopp-setzen", search.howTos("Wie kann ich einen Stop Loss setzen").getFirst().id());
        assertEquals("stopp-setzen", search.howTos("Verluste begrenzen").getFirst().id());
        assertEquals("chart-oeffnen", search.howTos("chart öffnen").getFirst().id());
        assertEquals("alarm-setzen", search.howTos("alarm").getFirst().id());
        assertEquals("limit", search.howTos("limit setzen").getFirst().id());
    }

    @Test void aWholeSentenceStillFindsTheClosestInstruction() {
        assertEquals("alarm-setzen", search.howTos("Kannst du mir einen Alarm geben, sobald Tesla wieder dreht?").getFirst().id());
    }

    @Test void aColumnTitleLeadsToItsTerm() {
        assertEquals("Spread", library.term("Spread (%)").orElseThrow().term());
        assertEquals("Spread", library.term("Spread %").orElseThrow().term());
        assertEquals("Omega", library.term("Omega:").orElseThrow().term());
        assertEquals("Basispreis", library.term("strike").orElseThrow().term());
        assertEquals("Impl. Vola", library.term("Impl. Vola in %").orElseThrow().term());
        assertTrue(library.term("Name").isEmpty());
    }

    private static GlossaryTerm term(String name, String brief, String... also) {
        return new GlossaryTerm(name, List.of(also), brief, "", "", null, List.of(), "", List.of(), null);
    }

    private static HowTo howTo(String id, String question, String answer, String... also) {
        return new HowTo(id, question, List.of(also), "", answer, List.of(), "");
    }
}
