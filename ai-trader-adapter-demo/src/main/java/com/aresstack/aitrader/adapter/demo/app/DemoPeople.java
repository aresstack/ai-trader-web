package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.SecurityFundamentals;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Who owns and runs a demo company, what it owns itself, where it can be reached and how the estimates for its running
 * year moved. All of it is invented; the names of the people are the words other languages use for an example, and the
 * addresses belong to the domain that is reserved for examples.
 */
final class DemoPeople {
    private static final List<String> FIRST = List.of("Mara", "Jonas", "Aylin", "Tom", "Elke", "Pavel", "Ines", "Karim", "Ruth", "Sven"),
            LAST = List.of("Beispiel", "Muster", "Probe", "Exempel", "Vorlage", "Modell");

    private final DemoCompanies.Company company;
    private final int index;

    DemoPeople(DemoCompanies.Company company) {
        this.company = company;
        index = DemoCompanies.everywhere().indexOf(company);
    }

    /** Adds what stands beside the portrait. */
    void attributes(Map<String, String> attributes, boolean american) {
        attributes.put("Streubesitz", percent(free()));
        attributes.put("Geschäftsjahr", "31.12.");
        attributes.put("Kontakt", "Demostraße " + (index + 1) + ", " + (american ? "Demo City" : "00000 Demostadt"));
        attributes.put("Email", "aktionaere@example.com");
        attributes.put("Internet", "www.example.com");
    }

    /** What is left of the shares when the large owners have theirs. */
    private double free() {
        return 100 - fund() - trust() - family();
    }

    private double fund() {
        return 6.4 + index % 5 * 0.7;
    }

    private double trust() {
        return 4.1 + index % 4 * 0.6;
    }

    private double family() {
        return index % 3 == 0 ? 21.5 + index % 7 : 3.2;
    }

    List<InfoSection> sections(DemoFigures.Year running, double worth) {
        List<InfoSection> sections = new ArrayList<>();
        sections.add(new InfoSection(SecurityFundamentals.OWNERS, List.of("Aktionär", "Anteil"), List.of(List.of("Streubesitz", percent(free())),
                List.of("Gründerfamilie", percent(family())), List.of("Demo Indexfonds", percent(fund())), List.of("Beispiel Vermögensverwaltung", percent(trust())))));
        sections.add(new InfoSection(SecurityFundamentals.MANAGEMENT, List.of("Name", "Funktion"),
                List.of(List.of(person(0), "Vorsitz"), List.of(person(1), "Finanzen"), List.of(person(2), "Vertrieb"))));
        sections.add(new InfoSection(SecurityFundamentals.SUPERVISORS, List.of("Name", "Funktion"),
                List.of(List.of(person(3), "Vorsitz"), List.of(person(4), "Stellvertretung"), List.of(person(5), ""), List.of(person(6), ""))));
        String word = company.instrument().name().split(" ")[0].equals("Demo") ? company.instrument().name().split(" ")[1] : company.instrument().name().split(" ")[0];
        sections.add(new InfoSection(SecurityFundamentals.HOLDINGS, List.of("Unternehmen", "Anteil"), List.of(List.of(word + " Service GmbH", "100,00 %"),
                List.of(word + " Nord Ltd.", percent(60 + index % 9 * 4)), List.of("Gemeinschaftswerk Beispiel", percent(25 + index % 6 * 4)))));
        // From four percent less than three months ago to eight percent more.
        double drift = (index % 7 - 2) * 0.02;
        sections.add(new InfoSection(SecurityFundamentals.REVISIONS, List.of("Kennzahl", "Aktuell", "vor 1 Monat", "vor 3 Monaten", "vor 1 Jahr"), List.of(
                moved("Umsatz", running.revenue() / 1_000, drift * 0.4, " Mrd."), moved("Ergebnis je Aktie", running.earnings(), drift, ""),
                moved("Dividende je Aktie", running.dividend(), drift * 0.3, ""), moved("KGV", worth / running.earnings(), -drift, ""))));
        return sections;
    }

    private static List<String> moved(String label, double value, double drift, String scale) {
        return List.of(label, number(value) + scale, number(value / (1 + drift * 0.35)) + scale, number(value / (1 + drift)) + scale, number(value / (1 + drift * 2.1)) + scale);
    }

    private String person(int which) {
        return FIRST.get((index * 3 + which * 7) % FIRST.size()) + " " + LAST.get((index + which * 5) % LAST.size());
    }

    private static String percent(double value) {
        return number(value) + " %";
    }

    private static String number(double value) {
        return String.format(Locale.GERMANY, "%.2f", value);
    }
}
