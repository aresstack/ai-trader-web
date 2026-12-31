package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A company's own mandatory announcements as company news: current reports (8-K, 6-K) and the
 * quarterly and annual reports from the SEC's filing index. The headline names the form and what
 * the company reported; the link leads to the original document at the SEC.
 */
public final class SecFilingNews implements ExternalNewsPort {
    public static final String PROVIDER = "sec-filings";
    private static final Set<String> FORMS = Set.of("8-K", "8-K/A", "6-K", "10-Q", "10-K", "20-F", "40-F");
    /** Item numbers of Form 8-K with what they stand for. */
    private static final Map<String, String> ITEMS = Map.ofEntries(
            Map.entry("1.01", "wesentlicher Vertrag geschlossen"),
            Map.entry("1.02", "wesentlicher Vertrag beendet"),
            Map.entry("1.03", "Insolvenzverfahren"),
            Map.entry("1.05", "wesentlicher Cybersicherheitsvorfall"),
            Map.entry("2.01", "Erwerb oder Verkauf von Vermögenswerten abgeschlossen"),
            Map.entry("2.02", "Geschäftsergebnisse"),
            Map.entry("2.03", "neue wesentliche Verbindlichkeit"),
            Map.entry("2.04", "vorzeitige Fälligkeit einer Verbindlichkeit"),
            Map.entry("2.05", "Kosten für Umbau oder Schließung"),
            Map.entry("2.06", "wesentliche Wertminderung"),
            Map.entry("3.01", "Hinweis auf Börsenausschluss oder Regelverstoß"),
            Map.entry("3.02", "nicht registrierter Verkauf von Aktien"),
            Map.entry("3.03", "Änderung der Aktionärsrechte"),
            Map.entry("4.01", "Wechsel des Abschlussprüfers"),
            Map.entry("4.02", "frühere Abschlüsse nicht mehr verlässlich"),
            Map.entry("5.01", "Kontrollwechsel"),
            Map.entry("5.02", "Wechsel in Vorstand oder Aufsichtsrat"),
            Map.entry("5.03", "Satzungsänderung"),
            Map.entry("5.07", "Abstimmungsergebnisse der Hauptversammlung"),
            Map.entry("7.01", "Mitteilung nach Regulation FD"),
            Map.entry("8.01", "sonstiges Ereignis"),
            Map.entry("9.01", "Abschlüsse und Anlagen"));

    private final SecHttp.Transport transport;
    private final SecDirectory directory;
    private final Duration lookback;
    private final int maxItems;
    private final ObjectMapper json = new ObjectMapper();

    SecFilingNews(SecHttp.Transport transport, SecDirectory directory, Duration lookback, int maxItems) {
        this.transport = transport;
        this.directory = directory;
        this.lookback = lookback;
        this.maxItems = maxItems;
    }

    @Override public String provider() {
        return PROVIDER;
    }

    @Override public String label() {
        return "SEC-Pflichtmeldungen";
    }

    @Override public String accessNote() {
        return "Automatischer Abruf des Meldungsverzeichnisses der SEC zum ausgewählten Unternehmen, letzte "
                + lookback.toDays() + " Tage";
    }

    /** Mandatory announcements belong to a company, so there are none about the market as a whole. */
    @Override public List<ExternalNewsItem> marketNews(Instant now) {
        throw new NotCovered("gibt es nur zu einzelnen Unternehmen");
    }

    @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
        SecDirectory.Company company = directory.byTicker(symbol)
                .orElseThrow(() -> new NotCovered("Die SEC führt kein Unternehmen mit dem Symbol " + symbol + "."));
        JsonNode recent;
        try {
            recent = json.readTree(SecReports.get(transport, URI.create(String.format(SecReports.SUBMISSIONS, company.paddedCik()))).body())
                    .path("filings").path("recent");
        } catch (IOException unreadable) {
            throw new IllegalStateException("Meldungsverzeichnis der SEC ist nicht lesbar.");
        }
        JsonNode forms = recent.path("form");
        if (!forms.isArray()) throw new IllegalStateException("Meldungsverzeichnis der SEC hat ein unbekanntes Format.");
        Instant oldest = now.minus(lookback);
        List<ExternalNewsItem> result = new ArrayList<>();
        for (int index = 0; index < forms.size() && result.size() < maxItems; index++) {
            String form = forms.get(index).asText("");
            if (!FORMS.contains(form)) continue;
            String accession = recent.path("accessionNumber").path(index).asText("");
            String document = recent.path("primaryDocument").path(index).asText("");
            Instant published = instant(recent.path("acceptanceDateTime").path(index).asText(""));
            if (accession.isBlank() || document.isBlank() || published == null || published.isBefore(oldest)) continue;
            String address = String.format(SecReports.ARCHIVE, company.cik(), accession.replace("-", ""), document);
            result.add(new ExternalNewsItem(PROVIDER, NewsKind.NEWS,
                    title(company.title(), form, recent.path("items").path(index).asText(""),
                            recent.path("primaryDocDescription").path(index).asText("")),
                    "SEC EDGAR", "en", address, published, null, now, List.of(NewsLink.company(company.ticker(), true))));
        }
        return result;
    }

    /** E.g. "Demo Corp: Pflichtmeldung 8-K – Geschäftsergebnisse; Abschlüsse und Anlagen". */
    static String title(String company, String form, String items, String description) {
        List<String> topics = new ArrayList<>();
        for (String item : items.split(",")) {
            String key = item.strip();
            if (key.isEmpty()) continue;
            topics.add(ITEMS.getOrDefault(key, "Punkt " + key));
        }
        String what = switch (form) {
            case "10-Q" -> "Quartalsbericht 10-Q";
            case "10-K" -> "Jahresbericht 10-K";
            case "20-F", "40-F" -> "Jahresbericht " + form;
            case "6-K" -> "Mitteilung 6-K";
            default -> "Pflichtmeldung " + form;
        };
        String detail = !topics.isEmpty() ? String.join("; ", topics)
                : description.isBlank() || description.equalsIgnoreCase(form) ? "" : description.strip();
        String name = company == null || company.isBlank() ? "" : company.strip() + ": ";
        return name + what + (detail.isEmpty() ? "" : " – " + detail);
    }

    private static Instant instant(String text) {
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException unreadable) {
            return null;
        }
    }
}
