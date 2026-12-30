package com.aresstack.aitrader.adapter.demo.app;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What the invented English headlines of the demo say in German. No language model answers in the demo mode, so the
 * translations a user would see are written down here; a headline without one stays English, as it would without a model.
 */
public final class DemoGermanNews {
    private DemoGermanNews() {
    }

    /** By the original headline. */
    public static Map<String, String> headlines() {
        Map<String, String> german = new LinkedHashMap<>();
        german.put("Simulated headline: demo markets open little changed", "Erfundene Meldung: Demo-Märkte eröffnen kaum verändert");
        german.put("Simulated headline: invented survey sees steady demand", "Erfundene Meldung: ausgedachte Umfrage sieht stabile Nachfrage");
        german.put("Simulated headline: demo sector index holds its range", "Erfundene Meldung: Demo-Branchenindex bleibt in seiner Spanne");
        for (DemoCompanies.Company company : DemoCompanies.everywhere()) {
            String name = company.instrument().name();
            german.put("Simulated headline: " + name + " presents invented quarterly figures", "Erfundene Meldung: " + name + " legt ausgedachte Quartalszahlen vor");
            german.put("Simulated headline: " + name + " names a fictitious new plant", "Erfundene Meldung: " + name + " nennt einen erdachten neuen Standort");
        }
        world(german, "US weighs new tariffs on imported semiconductors", "USA erwägen neue Zölle auf importierte Halbleiter");
        world(german, "US to impose 25% tariffs on imported chips from next month", "USA wollen ab nächstem Monat 25 Prozent Zoll auf importierte Chips erheben");
        world(german, "US raises tariffs on Chinese batteries", "USA erhöhen Zölle auf Batterien aus China");
        world(german, "US threatens additional tariffs on Chinese goods", "USA drohen mit weiteren Zöllen auf Waren aus China");
        world(german, "China tightens export controls on rare earths", "China verschärft Ausfuhrkontrollen für Seltene Erden");
        world(german, "Fed official sees case for higher rates if inflation stays hot", "Fed-Vertreter hält höhere Zinsen für möglich, falls die Inflation hoch bleibt");
        world(german, "Fed minutes show officials open to lower rates", "Fed-Protokoll: Notenbanker offen für niedrigere Zinsen");
        world(german, "Fed chair signals further rate cuts", "Fed-Vorsitz deutet weitere Zinssenkungen an");
        world(german, "ECB seen raising rates once more in spring", "EZB dürfte die Zinsen im Frühjahr noch einmal anheben");
        world(german, "Bank of Japan raises key rate to highest since 1995", "Bank of Japan hebt den Leitzins auf den höchsten Stand seit 1995");
        world(german, "US consumer prices rise faster than expected", "US-Verbraucherpreise steigen schneller als erwartet");
        world(german, "China plans more stimulus to support growth", "China plant weitere Konjunkturhilfen");
        world(german, "Oil rises as tankers avoid the Strait of Hormuz", "Ölpreis steigt, weil Tanker die Straße von Hormus meiden");
        world(german, "Brent climbs to highest since 2023", "Ölsorte Brent steigt auf den höchsten Stand seit 2023");
        world(german, "Container rates jump as ships avoid the Red Sea after new attacks", "Containerfrachten springen nach oben, weil Schiffe nach neuen Angriffen das Rote Meer meiden");
        world(german, "Ukraine and Russia near ceasefire agreement", "Ukraine und Russland stehen kurz vor einer Waffenruhe");
        world(german, "AI data center spending to hit record next year", "Ausgaben für KI-Rechenzentren dürften nächstes Jahr einen Rekord erreichen");
        world(german, "French presidential election: challenger takes narrow lead", "Präsidentschaftswahl in Frankreich: Herausforderer liegt knapp vorn");
        world(german, "US government shutdown looms as talks stall", "US-Regierung droht der Stillstand, Gespräche stocken");
        world(german, "Drug price caps would hit Corvanta Pharma, analysts say", "Preisdeckel für Medikamente würden Corvanta Pharma treffen, sagen Analysten");
        return german;
    }

    private static void world(Map<String, String> german, String english, String translated) {
        german.put("Demo: " + english, "Demo: " + translated);
    }
}
