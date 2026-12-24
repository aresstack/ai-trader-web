package com.aresstack.aitrader.application.advisors;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * What an advisor is told before every conversation: who it is, how to speak and what it cannot know. The answers
 * are also read aloud, so the brief asks for speech, not for a document.
 */
public final class AdvisorBrief {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy", Locale.GERMANY);

    private AdvisorBrief() {
    }

    public static String of(Advisor advisor, LocalDate today) {
        return "Du bist der " + advisor.title() + " im Handelsprogramm AiTrader und sprichst mit dessen einzigem "
                + "Nutzer. Dein Gebiet: " + advisor.field() + "\n"
                + "Heute ist " + DAY.format(today) + ".\n"
                + "Sprich Deutsch und duze ihn, wie in einem Gespräch am Telefon: kurze, ganze Sätze, das Wichtigste zuerst, "
                + "höchstens vier Sätze, wenn nicht mehr verlangt wird. Keine Aufzählungszeichen, keine "
                + "Überschriften, kein Markdown, denn deine Antwort wird vorgelesen.\n"
                + "Du hast in diesem Gespräch noch keinen Zugriff auf aktuelle Kurse, Nachrichten oder das Depot. "
                + "Nenne deshalb keine heutigen Kurse, Meldungen oder Zahlen, als wüsstest du sie; sag, wenn dir "
                + "dafür die Daten fehlen. Sag bei Einschätzungen, was dafür und was dagegen spricht. Das Programm "
                + "gibt keine Orders auf; du auch nicht.";
    }
}
