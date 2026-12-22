package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.port.NewsArticlePort;
import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.domain.NewsHeadline;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Invented headlines about the demo companies: a few per trading day of the last two weeks,
 * a pure function of the clock. Every headline says that it is simulated, and so does its text.
 */
public final class DemoNews implements NewsPort, NewsArticlePort {
    static final String SOURCE = "Demo-Nachrichten";
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final int DAYS = 14;
    private static final String[] TOPICS = {
            "%s legt Quartalszahlen vor", "%s hebt die Jahresprognose an", "%s meldet einen Großauftrag",
            "%s schlägt eine höhere Dividende vor", "Analysten bestätigen ihre Einstufung für %s", "%s senkt den Ausblick"};
    private static final String[] BODIES = {
            "Der Umsatz lag im abgelaufenen Quartal leicht über dem Vorjahr, das Ergebnis je Aktie im Rahmen der Erwartungen.",
            "Der Vorstand rechnet für das laufende Jahr mit einem Wachstum am oberen Ende der bisherigen Spanne.",
            "Der Auftrag läuft über mehrere Jahre und soll ab dem kommenden Quartal zum Umsatz beitragen.",
            "Über den Vorschlag stimmt die Hauptversammlung ab; der Termin steht im Ereigniskalender.",
            "Die Kursziele der befragten Häuser liegen nah beieinander; die Mehrheit rät weiter zum Halten.",
            "Als Grund nennt das Unternehmen höhere Kosten und eine schwächere Nachfrage im zweiten Halbjahr."};

    private final Clock clock;

    public DemoNews(Clock clock) {
        this.clock = clock;
    }

    @Override public List<NewsHeadline> loadNews() {
        Instant now = clock.instant();
        LocalDate today = now.atZone(ZONE).toLocalDate();
        List<NewsHeadline> headlines = new ArrayList<>();
        List<DemoCompanies.Company> companies = DemoCompanies.all();
        for (int back = 0; back < DAYS; back++) {
            LocalDate day = today.minusDays(back);
            if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
            Instant opening = day.atTime(LocalTime.of(9, 0)).atZone(ZONE).toInstant();
            if (!opening.isAfter(now)) {
                headlines.add(new NewsHeadline("DEMO-N-" + day + "-M", opening, "Simulierte Meldung: Demo-Index eröffnet wenig verändert", SOURCE));
            }
            for (int index = 0; index < companies.size(); index++) {
                if (Math.floorMod(day.toEpochDay() + index, 4) != 0) continue;
                Instant time = day.atTime(LocalTime.of(8, 10)).plusMinutes(index * 41L).atZone(ZONE).toInstant();
                if (time.isAfter(now)) continue;
                DemoCompanies.Company company = companies.get(index);
                int topic = topic(day, index);
                headlines.add(new NewsHeadline("DEMO-N-" + day + "-" + index, time,
                        "Simulierte Meldung: " + TOPICS[topic].formatted(company.instrument().name()), SOURCE,
                        List.of(company.instrument().id())));
            }
        }
        headlines.sort(Comparator.comparing(NewsHeadline::time).reversed());
        return List.copyOf(headlines);
    }

    @Override public List<NewsHeadline> loadNews(Instant since) {
        // A caller counts back from the real time; with a frozen demo clock the period is moved to the demo's time.
        java.time.Duration ahead = java.time.Duration.between(clock.instant(), Instant.now());
        Instant from = ahead.compareTo(java.time.Duration.ofMinutes(1)) > 0 ? since.minus(ahead) : since;
        return loadNews().stream().filter(headline -> !headline.time().isBefore(from)).toList();
    }

    @Override public String loadBody(String newsId) {
        String note = "\n\nDiese Meldung ist frei erfunden und gehört zu den Demo-Daten. Sie beschreibt kein reales Unternehmen.";
        if (newsId == null || !newsId.startsWith("DEMO-N-")) return "Zu dieser Meldung gibt es in den Demo-Daten keinen Text.";
        // DEMO-N-<yyyy-mm-dd>-<company index or M>
        String rest = newsId.substring("DEMO-N-".length());
        if (rest.length() < 12) return "Zu dieser Meldung gibt es in den Demo-Daten keinen Text.";
        String suffix = rest.substring(11);
        if (suffix.equals("M")) return "Der Demo-Index startet ohne große Bewegung in den Handelstag." + note;
        try {
            LocalDate day = LocalDate.parse(rest.substring(0, 10));
            int index = Integer.parseInt(suffix);
            DemoCompanies.Company company = DemoCompanies.all().get(index);
            int topic = topic(day, index);
            return TOPICS[topic].formatted(company.instrument().name()) + ". " + BODIES[topic] + note;
        } catch (RuntimeException unknown) {
            return "Zu dieser Meldung gibt es in den Demo-Daten keinen Text.";
        }
    }

    private static int topic(LocalDate day, int index) {
        return Math.floorMod(day.toEpochDay() / 4 + index * 5L, TOPICS.length);
    }
}
