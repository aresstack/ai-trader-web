package com.aresstack.aitrader.domain.replay;

import java.util.Locale;
import java.util.Optional;

/**
 * The series of exercises. The id is stable: lessons name it and the results are stored under it.
 */
public enum ReplayExercise {
    FALLING_KNIFE("fallendes-messer", "Fallendes Messer oder Erholung?", "Der Kurs ist gerade stark gefallen.",
            "Ein scharfer Rückgang: Kaufst du, wartest du ab oder lässt du die Finger davon?", Play.TRADE, 40, "ruecksetzer/messer-oder-erholung"),
    STOP("stopp-setzen", "Wo gehört der Stopp hin?", "Gekauft wird heute, nur der Stopp fehlt noch.",
            "Der Kauf steht fest. Zieh den Stopp dorthin, wo er schützt und trotzdem hält.", Play.STOP, 40, "order/stop-und-stop-limit"),
    TREND("trend-oder-seitwaerts", "Trend oder Seitwärts?", "Was tut der Kurs im markierten Abschnitt?",
            "Erkennen, ob ein Kurs steigt, fällt oder nur pendelt, und sehen, wie es weitergeht.", Play.NAME, 25, "chart/trend"),
    PATTERN("muster-erkennen", "Muster erkennen", "Welches Muster zeigt der markierte Abschnitt?",
            "Formationen im Kursverlauf finden und sehen, was danach kam.", Play.NAME, 25, "chart/muster"),
    BREAKOUT("ausbruch", "Ausbruch echt oder falsch?", "Der Kurs steigt gerade über sein altes Hoch.",
            "Der Kurs verlässt seine Spanne nach oben: Springst du auf oder fällt er wieder zurück?", Play.TRADE, 40, "chart/unterstuetzung-widerstand"),
    SELLING("verkaufen-lernen", "Gewinne laufen lassen", "Du bist im Plus. Verkaufen oder halten?",
            "Du hältst eine Aktie im Gewinn und entscheidest Tag für Tag, wann du verkaufst.", Play.HOLD, 40, "risiko/kopf-und-bauch"),
    WARRANT("schein-waehlen", "Welcher Optionsschein passt?", "Welcher Schein passt zu deinem Plan?",
            "Drei Scheine auf dieselbe Aktie, nur einer hält deinen Plan durch. Danach läuft das Rennen.", Play.PICK, 40, "derivate/optionsschein-auswaehlen");

    /** What the user does in a case. */
    public enum Play {
        /** Buy, wait or leave it; then stop, target and selling by hand. */
        TRADE,
        /** Bought at once; the user only sets the stop. */
        STOP,
        /** Bought long ago; the user decides when to sell. */
        HOLD,
        /** One of several answers. */
        NAME,
        /** One of several warrants on the share, bought at once and held for the planned time. */
        PICK
    }

    private final String id;
    private final String title;
    private final String question;
    private final String summary;
    private final Play play;
    private final int days;
    private final String lesson;

    ReplayExercise(String id, String title, String question, String summary, Play play, int days, String lesson) {
        this.id = id;
        this.title = title;
        this.question = question;
        this.summary = summary;
        this.play = play;
        this.days = days;
        this.lesson = lesson;
    }

    public String id() {
        return id;
    }

    public String title() {
        return title;
    }

    /** What is asked beside the chart of every case. */
    public String question() {
        return question;
    }

    /** One sentence on what is practised. */
    public String summary() {
        return summary;
    }

    public Play play() {
        return play;
    }

    /** How many trading days a case goes on after the day it asks about; the most there can be where a case has its own time. */
    public int days() {
        return days;
    }

    /** Id of the school's lesson that explains what is practised here. */
    public String lesson() {
        return lesson;
    }

    /** True when a case ends with money won or lost with the share, false when it is about the right answer. */
    public boolean trades() {
        return play != Play.NAME && play != Play.PICK;
    }

    public static Optional<ReplayExercise> of(String id) {
        if (id == null) return Optional.empty();
        String wanted = id.strip().toLowerCase(Locale.ROOT);
        for (ReplayExercise exercise : values()) if (exercise.id.equals(wanted)) return Optional.of(exercise);
        return Optional.empty();
    }
}
