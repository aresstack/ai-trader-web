package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InterruptionTest {
    private static final String OWN = "Die Europäische Zentralbank lässt die Leitzinsen unverändert. "
            + "Für Anleihen heißt das: Die Renditen bleiben vorerst, wo sie sind.";

    @Test
    void theVoicesOwnWordsFromTheLoudspeakersAreNoInterruption() {
        assertFalse(Interruption.of("die Leitzinsen unverändert. Für Anleihen heißt das", OWN).interrupts());
    }

    @Test
    void ownWordsUnderstoodALittleDifferentlyStillCountAsOwn() {
        // A letter off, an ending cut by the edge of the recording, a compound heard as its parts.
        assertFalse(Interruption.of("Zentralbank lässt die Leitzinssen unveränder. Für Anleihe heisst das, die Rendite", OWN)
                .interrupts());
        assertFalse(Interruption.of("die Leit Zinsen unverändert", OWN).interrupts());
    }

    @Test
    void listeningAlongDoesNotStopTheVoice() {
        assertFalse(Interruption.of("Mhm.", "").interrupts());
        assertFalse(Interruption.of("Ja, genau. Okay.", "").interrupts());
        assertFalse(Interruption.of("die Leitzinsen unverändert. Aha, okay. Für Anleihen", OWN).interrupts());
    }

    @Test
    void whatWhisperInventsForNoiseIsNoInterruption() {
        assertFalse(Interruption.of("Untertitel der Amara.org-Community", "").interrupts());
        assertFalse(Interruption.of("Untertitelung des ZDF, 2020", "").interrupts());
        assertFalse(Interruption.of("[Musik] (Husten) *räuspert sich*", "").interrupts());
        assertFalse(Interruption.of("Vielen Dank fürs Zuschauen!", "").interrupts());
    }

    @Test
    void oneForeignWordAloneIsNotEnough() {
        assertFalse(Interruption.of("die Leitzinsen unverändert Tisch für Anleihen", OWN).interrupts());
    }

    @Test
    void twoWordsOfTheUsersOwnInterrupt() {
        Interruption.Verdict verdict = Interruption.of("lässt die Leitzinsen was heißt das für meine Aktien", OWN);

        assertTrue(verdict.interrupts());
        assertTrue(verdict.words().contains("aktien"), verdict.words().toString());
    }

    @Test
    void aWordThatAsksToStopIsEnoughByItself() {
        assertTrue(Interruption.of("die Leitzinsen unverändert. Stopp!", OWN).interrupts());
        assertTrue(Interruption.of("Warte mal.", "").interrupts());
        assertTrue(Interruption.of("Moment.", "").interrupts());
    }

    @Test
    void aStopWordTheVoiceIsSayingItselfDoesNotStopIt() {
        assertFalse(Interruption.of("im Moment", "Die Renditen bleiben im Moment, wo sie sind.").interrupts());
    }

    @Test
    void numbersNeverCountBecauseTheyAreWrittenInManyWays() {
        assertFalse(Interruption.of("bei 3,5 % und 18.000", "Die Rendite liegt bei dreieinhalb Prozent.").interrupts());
    }

    /** Reads one after the other, as the growing recording is read; true once one of them interrupts. */
    private static boolean interrupts(String own, String... readings) {
        Interruption.Readings judge = new Interruption.Readings();
        for (String reading : readings) if (judge.next(reading, own).interrupts()) return true;
        return false;
    }

    // What follows was recognised by a small Whisper from a simulated room: the voice over loudspeakers with
    // reverberation, read in windows of four seconds every half second, with and without somebody speaking.

    @Test
    void theVoicesEchoGarbledByRoomAndRecognitionNeverInterruptsReadingAfterReading() {
        assertFalse(interrupts(OWN,
                "Die Europäische Zentralbank lässt die Leitzinsen in Fett.",
                "Die Europäische Zentralbank lässt die Leitzinsen unverhindert.",
                "Europäische Zentralbank lässt die Leitzinsen umverendet.",
                "Zentralbank lässt die Leitzinsen unverändert. Für Anleihen heißt das.",
                "Bank lässt die Leitzinsen umverhindert. Für einen Leinreichspass, direkt in die",
                "die Leitzinsen und verendet. Für einen Leinheißbass, die Rennliten",
                "und verändert. Für Anlein heißt das, die Renditen bleiben vorerst",
                "Für Anlein heißt das, die Rändigen bleiben vorerst wo sie sind."));
        assertFalse(interrupts(OWN,
                "Die Rennlitenweiten sind unverkündet. Für Anleihen heißt das, die Renn",
                "Die Rennliten sind unverkündet. Für Anleihen heißt das, die Renditen bleiben"));
    }

    @Test
    void coughingAndTypingOverTheVoiceDoNotInterruptIt() {
        assertFalse(interrupts(OWN,
                "Bank lässt die Leitzinsen unverändert. Für online Reisbass, die Rente",
                "die Leitzhinsen und verendet. Für einen Leinheißbass, direkt in Leitz",
                "Die Rente in beiden Vorkehrs",
                "Für Anlein heißt das, die Rente in Leinen vorerst, wo sie sind.",
                "\"Amm Line\" heißt das. Die Rennen in der Vorherst, wo sie sind."));
        assertFalse(interrupts(OWN, "[Säge-Säge-Säge-Säge-Säge-Säge", "*Sie schnappt*", "[Maschinenblatt]"));
    }

    @Test
    void listeningAlongOverTheVoiceDoesNotInterruptIt() {
        assertFalse(interrupts(OWN,
                "Zentralbank lässt die Leitzinsen unverändert. Für einen Lein heißt das.",
                "Bank lässt die Leitzinsen unverändert. Für einen Lein heißt das, die Rennen",
                "Die Leitzhinsen verendet. Für einen Leinheißbass die reinen Beinen.",
                "Die Reihen bleiben vorherst.",
                "Für Anlein heißt das, die Räder bleiben vorerst, wo sie sind."));
        assertFalse(interrupts(OWN, "Mhm.", "Mhm.", "Ja, genau.", "Ja, genau."));
    }

    @Test
    void aQuestionSpokenIntoTheVoiceInterruptsOnceItStands() {
        assertTrue(interrupts(OWN,
                "Bank lässt die Leitzinsen umverändert. Für ein Leinreisbaß direkt",
                "Und wie tirel ist",
                "Und wie Teil er ist, Gold gehalten.",
                "Und wie teuer ist Gold geraten."));
        // With headphones nothing of the voice is in the microphone: the first reading with two words is enough.
        assertTrue(interrupts(OWN, "und wie", "und wie Teier ist", "Und wie teuer ist goldgezüge?"));
        assertFalse(interrupts(OWN, "und wie", "und wie Teier ist"));
    }

    @Test
    void askingForTheWordInterruptsWithTheFirstReading() {
        assertTrue(interrupts(OWN, "Warte mal!"));
        assertTrue(interrupts(OWN, "die Leitzinsen unverändert. Für Anleihen Moment, eine"));
        assertTrue(interrupts(OWN, "Stop!"));
    }

    @Test
    void theTurnIsFreedFromTheVoicesWordsRecordedBeforeIt() {
        // The voice was cut off in its first sentence; the second one never sounded.
        String sounding = "Die Europäische Zentralbank lässt die Leitzinsen unverändert.";
        assertEquals("Was heißt das für meine Aktien?",
                Interruption.withoutOwn("die Leitzinsen unverändert. Was heißt das für meine Aktien?", sounding));
        // Also when the recognition garbled the voice's words.
        assertEquals("Und wie teuer ist Gold gerade?",
                Interruption.withoutOwn("Bank lässt die Leitsinsen umverändert. Und wie teuer ist Gold gerade?", sounding));
    }

    @Test
    void aTurnThatMerelySharesAWordOrTwoWithTheVoiceStaysWhole() {
        assertEquals("Die Renditen? Welche denn?", Interruption.withoutOwn("Die Renditen? Welche denn?", OWN));
        assertEquals("Und der Dow?", Interruption.withoutOwn("Und der Dow?", ""));
    }

    @Test
    void aLoneStoppThatArrivesALetterOffCountsOnceItIsHeardAgain() {
        String own = "Die Europäische Zentralbank lässt die Leitzinsen unverändert.";
        Interruption.Readings readings = new Interruption.Readings();
        assertFalse(readings.next("Zentralbank lässt die Leitzinsen Top", own).interrupts());
        assertTrue(readings.next("lässt die Leitzinsen unverändert Top", own).interrupts());

        Interruption.Readings echoOnly = new Interruption.Readings();
        assertFalse(echoOnly.next("Zentralbank lässt die Leitzinsen", own).interrupts());
        assertFalse(echoOnly.next("lässt die Leitzinsen unverändert", own).interrupts());
        // Said alone while Hermes thinks, it is a turn of its own.
        assertTrue(Interruption.of("Stob!", "").interrupts());
        assertFalse(Interruption.of("Mhm.", "").interrupts());
    }

    /** Turns of the first real conversation (29.12.2026) that were the advisor's own answers from the loudspeakers. */
    @Test
    void anAnswerComingBackFromTheLoudspeakersIsNoTurnOfTheUser() {
        String own = "Du bist wütend, und das verstehe ich. Ich habe dir mehrmals etwas angeboten, das nicht geht, und "
                + "dich dabei hingehalten. Das tut mir leid. Ich blende das Volumen nicht mehr ein, denn im "
                + "DAX-Minutenchart gibt es keins. Wenn du mit dem Chart weitermachen willst, schauen wir uns Tagesdaten "
                + "an, da ist mehr zu sehen.";
        assertTrue(Interruption.echo("Wenn wir mit dem Chart weitermachen, schauen wir uns Tagesdaten an, da ist mehr "
                + "zu sehen.", own));
        String earlier = "Was ich sicher weiß: Der Kurs ist von knapp 26.490 wieder auf etwa 26.501 gestiegen, das sind "
                + "gut zehn Punkte. Mehr sagt der Kurs allein nicht. " + own;
        assertTrue(Interruption.echo("Das ist sicherweise. Der Kurs ist von knapp 6.20.790 wieder auf etwa 6.20.501 "
                + "gestiegen. Das sind gut 10 Punkte.", earlier));

        // What the user really said stays, also where it uses the advisor's words or follows its echo.
        assertFalse(Interruption.echo("Wie oft soll ich dir noch sagen, dass du es nicht einblenden kannst, weil da "
                + "kein Volumen ist?", own));
        assertFalse(Interruption.echo("Ja.", own));
        assertFalse(Interruption.echo("Ja, mach das bitte.", own));
        String said = "Ich sage es kurz: Ich blende dir das Volumen im DAX-Chart ein, damit du siehst, wie viel Umsatz "
                + "hinter den Minuten steckt. Soll ich?";
        String mixed = "Ich sage es kurz. Ich blende wieder das Volumen der X-Charter ein. Du kannst es nicht "
                + "einblenden, da ist kein Volumen.";
        assertFalse(Interruption.echo(mixed, said));
        String users = Interruption.withoutOwn(mixed, said);
        assertTrue(users.endsWith("Du kannst es nicht einblenden, da ist kein Volumen."), users);
        assertFalse(users.contains("Ich sage es kurz"), users);
    }
}
