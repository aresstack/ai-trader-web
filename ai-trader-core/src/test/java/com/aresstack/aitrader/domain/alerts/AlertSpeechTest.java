package com.aresstack.aitrader.domain.alerts;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.conditions.NewsCondition;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TimeCondition;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AlertSpeechTest {
    private static final Instant NOW = Instant.parse("2027-03-10T09:00:00Z");
    private static final Instrument DEMO = new Instrument("demo-a", "DEMO INDUSTRIE AG NA O.N.", "Demo", "EUR");

    private static Alert alert(Instrument instrument, AlertCondition condition, String sentence) {
        return new Alert("a", instrument, null, condition, "", "", "", false, null, false, false, NOW, null, AlertMemory.EMPTY, NOW,
                new AlertHit(NOW, null, "", sentence, "", false, false));
    }

    private static Alert price(String sentence) {
        return alert(DEMO, PriceCondition.below(new BigDecimal("200")), sentence);
    }

    @Test void saysWhatHappenedAndSinceWhen() {
        assertEquals("DEMO Industrie ist unter 200 Euro gefallen, minus 3,1 Prozent, seit den Zahlen von heute Morgen.",
                AlertSpeech.of(price("ist unter 200,00 € gefallen"), new BigDecimal("-3.14"), "seit den Zahlen von heute Morgen"));
        assertEquals("DEMO Industrie ist über 24300,50 Punkte gestiegen, heute plus 0,4 Prozent.",
                AlertSpeech.of(price("ist über 24.300,50 Pkt. gestiegen"), new BigDecimal("0.4"), ""));
        assertEquals("DEMO Industrie ist unter 200 Euro gefallen.", AlertSpeech.of(price("ist unter 200,00 € gefallen"), null, ""));
    }

    @Test void saysThePercentageOnlyOnce() {
        assertEquals("DEMO Industrie ist heute um 3,1 Prozent gefallen.",
                AlertSpeech.of(price("ist heute um 3,1 % gefallen"), new BigDecimal("-3.14"), ""));
    }

    @Test void aHeadlineOrAReminderSaysNothingAboutThePrice() {
        assertEquals("DEMO Industrie ist in den Nachrichten: Neues Werk in Ulm.",
                AlertSpeech.of(alert(DEMO, new NewsCondition(List.of()), "ist in den Nachrichten: Neues Werk in Ulm"), new BigDecimal("-3"), "x"));
        assertEquals("DEMO Industrie: Gewinnmitnahme prüfen.", AlertSpeech.of(alert(DEMO, new TimeCondition(NOW, "Gewinnmitnahme prüfen"),
                ": Gewinnmitnahme prüfen"), null, ""));
        assertEquals("Zinsentscheid um halb drei!", AlertSpeech.of(alert(null, new TimeCondition(NOW, ""), "Zinsentscheid um halb drei!"), null, ""));
    }

    @Test void usesTheNamePeopleSay() {
        assertEquals("Volkswagen", AlertSpeech.name("VOLKSWAGEN AG VZO O.N."));
        assertEquals("SAP", AlertSpeech.name("SAP SE"));
        assertEquals("Mercedes-Benz Group", AlertSpeech.name("MERCEDES-BENZ GROUP AG"));
        assertEquals("Deutsche Bank", AlertSpeech.name("Deutsche Bank AG"));
        assertEquals("AG", AlertSpeech.name("AG"), "a name of nothing else stays");
    }
}
