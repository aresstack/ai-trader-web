package com.aresstack.aitrader.application.daily;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ReportSentencesTest {
    @Test
    void endsASentenceOnlyWhereANewOneBegins() {
        assertEquals(List.of("Der Schein läuft bis zum 17. April.", "Dann ist Schluss."), ReportSentences.of("Der Schein läuft bis zum 17. April. Dann ist Schluss."));
        assertEquals(List.of("Im 3. Quartal waren es 1,2 Mrd. $ Umsatz.", "Das ist viel."), ReportSentences.of("Im 3. Quartal waren es 1,2 Mrd. $ Umsatz. Das ist viel."));
        assertEquals(List.of("Banken, z. B. in Frankfurt, verdienen mehr."), ReportSentences.of("Banken, z. B. in Frankfurt, verdienen mehr."));
        assertEquals(List.of("Er schloss bei 24.318.", "Und morgen?", "Mal sehen!"), ReportSentences.of("Er schloss bei 24.318. Und morgen? Mal sehen!"));
        assertEquals(List.of("„Zölle kommen“, meldet die Agentur.", "Es bleibt ruhig."), ReportSentences.of("„Zölle kommen“, meldet die Agentur. Es bleibt ruhig."));
    }

    @Test
    void keepsAQuotationMarkWithItsSentence() {
        assertEquals(List.of("Dazu heißt es: „Die Zinsen bleiben.“", "Mehr nicht."), ReportSentences.of("Dazu heißt es: „Die Zinsen bleiben.“ Mehr nicht."));
    }
}
