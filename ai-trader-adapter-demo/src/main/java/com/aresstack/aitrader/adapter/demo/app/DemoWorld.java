package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.impact.ImpactRules.Exposure;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.impact.Industry;
import com.aresstack.aitrader.application.impact.Source;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The world of the demo mode: invented political and economic headlines of the last weeks, which the Weltlage gathers
 * into events, and the invented companies the way the impact chain needs them, with invented shares of sales. Every
 * headline says that it is made up, because "Die Fed senkt den Leitzins" looks real on a picture of the program.
 */
public final class DemoWorld {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final String GERMAN = "Demo-Ticker", ENGLISH = "Demo Wire";
    private static final Source INVENTED = new Source("demo", "Demo-Daten, frei erfunden", "", "");

    /** @param daysAgo days before today, @param time in Germany */
    private record Story(int daysAgo, String time, String publisher, String title) {
    }

    private static final List<Story> STORIES = List.of(
            // tariffs on chips: an event of nine days that gets sharper
            de(9, "14:10", "USA leiten Untersuchung zu Zöllen auf Halbleiter ein"),
            en(8, "15:20", "US weighs new tariffs on imported semiconductors"),
            de(6, "16:45", "USA drohen mit Zöllen von 25 Prozent auf Halbleiter"),
            de(5, "08:05", "Taiwan und Südkorea warnen vor US-Zöllen auf Chips"),
            en(3, "19:30", "US to impose 25% tariffs on imported chips from next month"),
            de(3, "20:15", "Lumoptic Devices rechnet wegen neuer Halbleiterzölle mit höheren Kosten"),
            de(2, "10:40", "Neue US-Zölle auf Halbleiter: Pixelmoor Semiconductor prüft Fertigung in Arizona"),
            de(1, "17:25", "US-Zölle auf Halbleiter sollen in Stufen steigen"),
            de(0, "07:50", "Chipzölle: Computerhersteller kündigen höhere Preise an"),
            // the dispute with China, off and on for weeks
            de(24, "13:00", "USA und China verhandeln wieder über Zölle"),
            de(20, "09:30", "China verhängt Gegenzölle auf Agrargüter aus den USA"),
            en(17, "18:10", "US raises tariffs on Chinese batteries"),
            de(12, "11:15", "Handelsstreit: China droht den USA mit Vergeltung"),
            en(7, "16:30", "US threatens additional tariffs on Chinese goods"),
            de(4, "06:40", "China kündigt Gegenzölle auf Waren aus den USA an"),
            de(1, "14:55", "US-Regierung verschärft Zölle auf Waren aus China"),
            de(10, "08:20", "China beschränkt die Ausfuhr Seltener Erden"),
            en(9, "12:35", "China tightens export controls on rare earths"),
            de(3, "09:05", "Autobauer warnen vor Engpass bei Seltenen Erden"),
            // cars: heading for an agreement
            de(15, "15:40", "USA drohen mit Zöllen von 20 Prozent auf Autos aus Europa"),
            de(11, "10:25", "Demo Automobil AG: Neue US-Autozölle würden jedes vierte Fahrzeug treffen"),
            de(5, "18:45", "EU und USA sprechen über Ausnahmen bei den Autozöllen"),
            de(2, "21:10", "USA setzen Zölle auf Autos aus Europa für 90 Tage aus"),
            de(1, "09:35", "Einigung im Zollstreit: US-Autozölle sollen sinken"),
            // central banks
            en(21, "17:05", "Fed official sees case for higher rates if inflation stays hot"),
            de(14, "20:05", "US-Notenbank lässt den Leitzins unverändert"),
            en(9, "20:00", "Fed minutes show officials open to lower rates"),
            de(6, "15:10", "Schwacher Arbeitsmarktbericht aus den USA: Wetten auf Zinssenkung der Fed nehmen zu"),
            de(2, "20:02", "Fed senkt den Leitzins um einen Viertelpunkt"),
            en(1, "19:20", "Fed chair signals further rate cuts"),
            de(0, "08:30", "Märkte rechnen mit weiterer Zinssenkung der Fed"),
            de(16, "14:15", "EZB lässt den Leitzins unverändert"),
            de(8, "11:50", "EZB-Notenbanker: Zinsen könnten noch einmal steigen"),
            en(3, "13:40", "ECB seen raising rates once more in spring"),
            en(5, "04:10", "Bank of Japan raises key rate to highest since 1995"),
            // economy
            en(12, "14:32", "US consumer prices rise faster than expected"),
            de(11, "14:35", "Inflation in den USA steigt auf 3,4 Prozent"),
            de(9, "11:02", "Inflation im Euroraum sinkt auf 2,1 Prozent"),
            de(14, "08:02", "Industrieproduktion in Deutschland schrumpft im dritten Monat in Folge"),
            de(3, "10:01", "Geschäftsklima in Deutschland hellt sich auf"),
            de(17, "05:30", "China beschließt Konjunkturpaket für den Immobilienmarkt"),
            en(6, "06:15", "China plans more stimulus to support growth"),
            // oil, sea routes, Middle East
            de(10, "16:20", "Ölpreis steigt nach Kürzung der OPEC+"),
            de(8, "07:15", "Iran droht mit Sperrung der Straße von Hormus"),
            en(7, "09:45", "Oil rises as tankers avoid the Strait of Hormuz"),
            de(6, "12:20", "Drohnenangriff trifft Tanker im Roten Meer"),
            de(5, "13:30", "Reedereien fahren Umwege, Frachtraten steigen"),
            en(4, "15:05", "Brent climbs to highest since 2023"),
            de(3, "07:25", "Israel und Iran tauschen Angriffe aus"),
            de(2, "17:45", "Ölpreis springt auf den höchsten Stand seit zwei Jahren"),
            en(1, "10:15", "Container rates jump as ships avoid the Red Sea after new attacks"),
            de(0, "09:10", "Rohöl verteuert sich weiter: Petrovane Energy erhöht die Förderung"),
            // Ukraine and defence
            de(18, "06:50", "Russland greift ukrainische Energieanlagen mit Drohnen an"),
            de(9, "18:30", "Gespräche über Waffenruhe in der Ukraine vertagt"),
            de(3, "16:05", "Ukraine und Russland verhandeln über eine Waffenruhe"),
            en(1, "12:50", "Ukraine and Russia near ceasefire agreement"),
            de(12, "14:00", "NATO-Staaten wollen Verteidigungsausgaben auf 4 Prozent erhöhen"),
            de(6, "19:15", "Securanta Defense erhält Rüstungsauftrag über 4 Milliarden Dollar"),
            // data centres and electricity
            de(13, "22:10", "Arvenix Systems erhöht Ausgaben für KI-Rechenzentren auf 90 Milliarden Dollar"),
            en(8, "17:55", "AI data center spending to hit record next year"),
            de(4, "18:20", "Socianta baut Rechenzentrum für 12 Milliarden Dollar"),
            de(1, "11:30", "Strombedarf der Rechenzentren steigt schneller als gedacht"),
            de(5, "15:50", "Gridwell Electric baut Stromnetz für neue Rechenzentren aus"),
            // politics
            de(19, "18:00", "Knappes Rennen vor der Präsidentschaftswahl in Frankreich"),
            en(10, "20:40", "French presidential election: challenger takes narrow lead"),
            de(2, "08:55", "Wahlkampf in Frankreich: Streit über Steuern für Unternehmen"),
            de(6, "23:05", "Shutdown droht: US-Kongress streitet über den Haushalt"),
            en(4, "21:35", "US government shutdown looms as talks stall"),
            de(1, "07:10", "Einigung im Kongress: Shutdown in den USA abgewendet"),
            de(15, "19:45", "US-Regierung will Medikamentenpreise deckeln"),
            en(7, "19:05", "Drug price caps would hit Corvanta Pharma, analysts say"),
            // disasters and failures
            de(5, "05:20", "Erdbeben in Japan: Fabriken stehen still"),
            de(4, "07:35", "Nach dem Erdbeben in Japan laufen erste Fabriken wieder"),
            de(3, "12:15", "Cyberangriff legt Kassen von Pantrivo Markets lahm"),
            de(2, "13:20", "Pantrivo Markets: Systeme laufen nach Cyberangriff wieder"),
            // over by now, so the list of events also shows a quiet one
            de(31, "12:00", "Hafenstreik an der US-Ostküste beginnt"),
            de(28, "09:15", "Hafenstreik in den USA beendet: Einigung mit den Reedereien"));

    /** Ticker, or instrument id of a company at Demo Xetra, to its invented shares: country, percent, sales or supply. */
    private static final Map<String, List<Exposure>> LINKS = links();

    private DemoWorld() {
    }

    /** The headlines published until now, newest first. */
    static List<ExternalNewsItem> headlines(Instant now) {
        LocalDate today = now.atZone(ZONE).toLocalDate();
        List<ExternalNewsItem> items = new ArrayList<>();
        for (int index = 0; index < STORIES.size(); index++) {
            Story story = STORIES.get(index);
            Instant published = today.minusDays(story.daysAgo()).atTime(LocalTime.parse(story.time())).atZone(ZONE).toInstant();
            if (published.isAfter(now)) continue;
            items.add(new ExternalNewsItem("demo", NewsKind.NEWS, "Demo: " + story.title(), story.publisher(),
                    story.publisher().equals(ENGLISH) ? "en" : "de", "https://demo.invalid/world/" + index, published, null, now, List.of()));
        }
        items.sort(java.util.Comparator.comparing(ExternalNewsItem::publishedAt).reversed());
        return items;
    }

    /** The invented companies as rows of the impact chain's company list. */
    public static List<String[]> companies(Industries industries) {
        List<String[]> rows = new ArrayList<>();
        for (DemoCompanies.Company company : DemoCompanies.everywhere()) {
            boolean american = company.instrument().currency().equals("USD");
            String industry = industries.named(company.branch()).map(Industry::code).orElseThrow(
                    () -> new IllegalStateException("No industry for the demo label " + company.branch()));
            String name = company.instrument().name();
            rows.add(new String[] {company.isin(), name, industry, american ? "US" : "DE", american ? "US" : "DE", size(company), name});
        }
        return rows;
    }

    /** Invented shares of sales and purchases by country; empty for a company at home in one country only. */
    public static List<Exposure> links(String isin) {
        return LINKS.getOrDefault(isin, List.of());
    }

    private static String size(DemoCompanies.Company company) {
        if (company.open() == null) return "2";
        BigDecimal millions = new BigDecimal(company.open()).multiply(BigDecimal.valueOf(company.shares()));
        return millions.compareTo(BigDecimal.valueOf(300_000)) >= 0 ? "1" : millions.compareTo(BigDecimal.valueOf(40_000)) >= 0 ? "2" : "3";
    }

    private static Map<String, List<Exposure>> links() {
        Map<String, String> written = new LinkedHashMap<>();
        written.put("DEMO-LMOD", "CN 22, TW 14, supply TW 48");
        written.put("DEMO-PXMR", "CN 31, KR 12");
        written.put("DEMO-VTRY", "CN 18, supply TW 55");
        written.put("DEMO-DTMR", "CN 12, supply CN 28, supply TW 24");
        written.put("DEMO-KSTN", "DE 8, supply CN 21");
        written.put("DEMO-ARVX", "GB 8, DE 7, JP 6");
        written.put("DEMO-SCTA", "CN 11, GB 8");
        written.put("DEMO-EVTH", "DE 9, GB 7, supply CN 38, supply VN 12");
        written.put("DEMO-MLWK", "CA 10, CN 6, supply MX 27, supply CA 14");
        written.put("DEMO-TRHV", "CN 15, supply VN 41, supply CN 17");
        written.put("DEMO-GSTR", "FR 9, GB 8, CN 6");
        written.put("DEMO-HSTD", "CN 9, MX 5");
        written.put("DEMO-CRVT", "JP 8, DE 7, supply IE 30");
        written.put("DEMO-SLBX", "JP 7, CN 5, supply MX 15");
        written.put("DEMO-IRQL", "BR 9, DE 6, CN 5");
        written.put("DEMO-BLDO", "CN 8, AU 7");
        written.put("DEMO-CMVT", "CN 12, DE 8");
        written.put("DEMO-STMC", "CA 9, MX 6");
        written.put("DEMO-FRNC", "CN 7, FR 5");
        written.put("DEMO-US", "CN 26, TW 9");
        written.put("DEMO-A", "US 21, CN 17");
        written.put("DEMO-C", "US 16, CN 13");
        written.put("DEMO-F", "US 44, JP 6");
        written.put("DEMO-G", "CN 29, US 24, GB 6");
        written.put("DEMO-J", "US 35, GB 9");
        written.put("DEMO-K", "US 14, CN 11");
        Map<String, List<Exposure>> links = new LinkedHashMap<>();
        written.forEach((id, text) -> {
            String isin = DemoCompanies.byInstrumentId(id).orElseThrow().isin();
            List<Exposure> all = new ArrayList<>();
            for (String part : text.split(", ")) {
                boolean supply = part.startsWith("supply ");
                String[] words = (supply ? part.substring(7) : part).split(" ");
                all.add(new Exposure(isin, words[0], Double.valueOf(words[1]), supply ? Exposure.SUPPLY : Exposure.SALES, "erfunden", INVENTED));
            }
            links.put(isin, List.copyOf(all));
        });
        return Map.copyOf(links);
    }

    private static Story de(int daysAgo, String time, String title) {
        return new Story(daysAgo, time, GERMAN, title);
    }

    private static Story en(int daysAgo, String time, String title) {
        return new Story(daysAgo, time, ENGLISH, title);
    }
}
