package com.aresstack.aitrader.application.daily;

import org.junit.jupiter.api.Test;

import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FiguresTest {
    private static String read(String text) {
        return Figures.of(text).stream().map(figure -> figure.value().toPlainString() + " " + figure.unit() + (figure.sign() < 0 ? " -" : figure.sign() > 0 ? " +" : ""))
                .collect(Collectors.joining(", "));
    }

    @Test
    void readsNumbersWithTheirUnit() {
        assertEquals("1.8 PERCENT, 24318 POINTS", read("Der Index gewann 1,8 Prozent und steht bei 24.318 Punkten."));
        assertEquals("0.6 PERCENT -", read("Er liegt bei −0,6 % heute."));
        assertEquals("128.4 EURO, 1.08 DOLLAR", read("Sie kostet 128,40 €, der Euro 1,08 US-Dollar."));
        assertEquals("1200000000 EURO", read("Der Umsatz lag bei 1,2 Mrd. Euro."));
        assertEquals("3.5 PERCENT", read("Von 3.5 % ist die Rede."));
    }

    @Test
    void readsClockTimesAndDates() {
        assertEquals("1430 CLOCK", read("Um 14:30 Uhr kommt die Zahl."));
        assertEquals("1430 CLOCK", read("Um 14 Uhr 30 kommt die Zahl."));
        assertEquals("1500 CLOCK", read("Um 15 Uhr öffnet die Börse."));
        assertEquals("417 DATE", read("Der Schein läuft bis zum 17. April."));
        assertEquals("417 DATE", read("Der Schein läuft bis zum 17.04.2026."));
    }

    @Test
    void readsNumbersWrittenAsWords() {
        assertEquals("2 NONE", read("Zwei Werte stehen im Blick."));
        assertEquals("3 TIMES", read("Das ist dreimal so viel wie sonst."));
        assertEquals("0.5 TIMES", read("Der Kurs hat sich halbiert."));
        assertEquals("1 PERCENT", read("Es fehlt ein Prozent."));
        assertEquals("", read("Ein Tag im Plus liegt nahe, eine Meldung sticht heraus."));
    }
}
