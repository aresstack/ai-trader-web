package com.aresstack.aitrader.adapter.avatar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NumbersTest {
    @Test
    void numbersAreWrittenOutAsTheyAreSaid() {
        assertEquals("null", Numbers.number(0));
        assertEquals("eins", Numbers.number(1));
        assertEquals("siebzehn", Numbers.number(17));
        assertEquals("einundzwanzig", Numbers.number(21));
        assertEquals("einhunderteins", Numbers.number(101));
        assertEquals("vierundzwanzigtausenddreihundertfünfzig", Numbers.number(24350));
        assertEquals("eine Million zweihunderttausend", Numbers.number(1_200_000));
        assertEquals("zwei Millionen eintausendeins", Numbers.number(2_001_001));
    }

    @Test
    void figuresInATextAreSpelledWithCommaThousandsAndSigns() {
        assertEquals("Der DAX steht bei vierundzwanzigtausenddreihundertfünfzig Punkten.",
                Numbers.spelled("Der DAX steht bei 24.350 Punkten.").replaceAll(" +", " ").replace(" .", "."));
        assertEquals("plus null Komma acht Prozent", Numbers.spelled("+0,8 %").replaceAll(" +", " ").strip());
        assertEquals("null null sieben", Numbers.spelled("007").strip());
        assertEquals("zweitausendsechsundzwanzig", Numbers.spelled("2026").strip());
    }

    @Test
    void aFigureMovesTheMouthAsLongAsItsWords() {
        assertTrue(LipSync.seconds("24350") > LipSync.seconds("vierundzwanzig"));
        assertEquals(LipSync.seconds("zwölf"), LipSync.seconds("12"), 0.05);
    }
}
