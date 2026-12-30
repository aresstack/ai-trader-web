package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.application.world.WorldDates;
import com.aresstack.aitrader.application.world.WorldDates.Entry;
import com.aresstack.aitrader.domain.events.EventKind;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * What the invented events of the demo are heading for: a hearing, two steps of a tariff, an election, a deadline. The
 * dates move along with the day like the headlines of {@link DemoWorld} they belong to. The rate decisions stand in the
 * demo's economic calendar.
 */
public final class DemoWorldDates {
    public static final String NAME = "Politik-Kalender (Demo)";
    private static final String INVENTED = "Demo-Daten, frei erfunden";

    private DemoWorldDates() {
    }

    /** The invented dates as a source of the event calendar. */
    public static WorldDates source(Clock clock) {
        return new WorldDates(NAME, () -> between(LocalDate.now(clock.withZone(GermanMoment.ZONE))), clock);
    }

    static List<Entry> between(LocalDate today) {
        LocalDate election = today.plusDays(24).with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
        LocalDate month = today.plusMonths(2).withDayOfMonth(1);
        List<Entry> entries = new ArrayList<>(List.of(
                on(workday(today.plusDays(3)), "USA", "Anhörung zu den US-Zöllen auf Halbleiter", "zoelle-halbleiter",
                        "Hersteller und Kunden sagen, was der Zoll sie kosten würde. Danach legt die Regierung den Satz fest."),
                on(workday(today.plusDays(6)), "Belgien", "NATO-Gipfel zu den Verteidigungsausgaben", "ruestungsausgaben ukraine",
                        "Die Staaten wollen 4 Prozent ihrer Wirtschaftsleistung zusagen. Mehr Geld hieße mehr Aufträge für Rüstungsfirmen."),
                on(workday(today.plusDays(9)), "USA und China", "Zollgespräche zwischen den USA und China", "handelsstreit@CN seltene-erden",
                        "Beide Seiten verhandeln wieder über Zölle und Seltene Erden. Ein Ergebnis könnte die Kurse in beide Richtungen bewegen."),
                on(workday(today.plusDays(15)), "USA", "US-Regierung stellt Regeln für Arzneipreise vor", "medikamentenpreise",
                        "Erwartet wird ein Deckel für die teuersten Mittel. Für die Hersteller hieße das weniger Einnahmen."),
                on(workday(today.plusDays(17)), "USA", "Erste Stufe der US-Zölle auf Chips gilt", "zoelle-halbleiter",
                        "Auf eingeführte Chips kommen dann 10 Prozent. Wer in den USA fertigt, ist ausgenommen."),
                on(workday(today.plusDays(20)), "China", "Volkskongress in China beginnt", "china-hilfen",
                        "Die Regierung nennt ihr Wachstumsziel und neue Hilfen für die Wirtschaft."),
                on(election, "Frankreich", "Präsidentschaftswahl in Frankreich", "wahl@FR",
                        "Gewinnt niemand die Mehrheit, folgt zwei Wochen später die Stichwahl. Das Ergebnis kann den Euro und Banken bewegen."),
                on(election.plusWeeks(2), "Frankreich", "Stichwahl um die Präsidentschaft in Frankreich", "wahl@FR",
                        "Es treten die beiden Bestplatzierten des ersten Wahlgangs an."),
                on(workday(today.plusDays(44)), "USA", "Frist für den US-Haushalt", "us-haushalt",
                        "Bis dahin reicht das Geld, auf das sich der Kongress geeinigt hat. Danach stehen die Behörden sonst still."),
                on(workday(today.plusDays(47)), "USA", "Zweite Stufe der US-Zölle auf Chips gilt", "zoelle-halbleiter",
                        "Der Zoll steigt dann von 10 auf 25 Prozent."),
                on(today.plusDays(88), "USA", "Zollpause für Autos aus Europa endet", "zoelle-autos handelsstreit@EU",
                        "Ohne Einigung gilt danach wieder der volle Zoll. Das träfe vor allem deutsche Hersteller."),
                new Entry(month, month.with(TemporalAdjusters.lastDayOfMonth()), null, GermanMoment.ZONE, EventKind.POLITICS, "Saudi-Arabien",
                        "OPEC+ entscheidet über die Fördermengen", false, Set.of("oelpreis"),
                        "Mehr Öl drückt den Preis, weniger stützt ihn. Einen Tag haben die Länder noch nicht genannt.", INVENTED, "")));
        entries.sort(Comparator.comparing(Entry::first));
        return List.copyOf(entries);
    }

    private static Entry on(LocalDate day, String country, String title, String cases, String meaning) {
        return new Entry(day, day, null, GermanMoment.ZONE, EventKind.POLITICS, country, title, true, Set.of(cases.split(" ")), meaning, INVENTED, "");
    }

    /** Governments decide on workdays. */
    private static LocalDate workday(LocalDate day) {
        return day.getDayOfWeek().getValue() > 5 ? day.with(TemporalAdjusters.next(DayOfWeek.MONDAY)) : day;
    }
}
