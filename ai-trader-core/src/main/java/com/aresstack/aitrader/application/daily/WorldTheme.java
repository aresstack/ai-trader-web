package com.aresstack.aitrader.application.daily;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * What world news are about and which industries feel it. The consequences are general knowledge written by hand,
 * so a report can name them without a language model and without claiming anything about this very day.
 */
enum WorldTheme {
    TARIFFS("Zölle und Handelsstreit", 9,
            "\\bzoll|\\bzölle|strafzöll|gegenzöll|einfuhrzöll|handelsstreit|handelskrieg|handelsabkommen|ausfuhrverbot|ausfuhrkontroll|exportkontroll|exportbeschränk"
                    + "|\\btariffs?\\b|trade (war|deal|talks|tension|agreement)|import dut|export (ban|control|curb)",
            "Zölle treffen vor allem Autobauer, Maschinenbauer und Händler, weil sie viel über Grenzen liefern.",
            List.of("Autohersteller", "Autozulieferer", "Maschinenbau", "Einzelhandel", "Mode und Luxus", "Transport und Logistik", "Metalle und Bergbau")),
    WAR("Krieg und Sicherheit", 9,
            "\\bkrieg|angriff|rakete|waffenruhe|waffenstillstand|friedensgespr|\\bnato\\b|militär|truppen|drohne|\\bwar\\b|\\battacks?\\b|missile|ceasefire|military|troops|drone",
            "Spitzt sich eine Lage zu, sind Rüstungswerte, Öl und Gold gefragt; Fluglinien und Reiseanbieter leiden. Entspannt sie sich, läuft es umgekehrt.",
            List.of("Luftfahrt und Rüstung", "Öl und Gas", "Gold und Silber", "Fluggesellschaften", "Reisen und Freizeit")),
    CENTRAL_BANKS("Notenbanken und Zinsen", 8,
            "leitzins|zinsentscheid|zinssenk|zinserhöh|zinswende|\\bzinsen\\b|notenbank|zentralbank|\\bezb\\b|\\bfed\\b|bundesbank|federal reserve|interest rate"
                    + "|rate (cut|hike)|central bank|\\becb\\b|\\bfomc\\b",
            "Steigende Zinsen drücken Immobilien- und Technologiewerte und helfen Banken; sinkende Zinsen wirken umgekehrt.",
            List.of("Immobilien", "Wohnungsbau", "Banken", "Versicherungen", "Software", "Versorger")),
    SANCTIONS("Sanktionen", 7, "sanktion|embargo|sanctions?\\b",
            "Sanktionen verknappen Rohstoffe und treffen Firmen, die in dem Land verkaufen oder einkaufen.",
            List.of("Öl und Gas", "Metalle und Bergbau", "Banken", "Transport und Logistik")),
    OIL("Öl und Energie", 7,
            "\\böl\\b|ölpreis|rohöl|\\bopec\\b|erdgas|gaspreis|strompreis|energiepreis|\\boil\\b|crude|natural gas|\\blng\\b",
            "Teures Öl hilft den Förderern und belastet Fluglinien, Speditionen und die Chemie; billiges Öl wirkt umgekehrt.",
            List.of("Öl und Gas", "Öl-Dienstleister", "Fluggesellschaften", "Chemie", "Transport und Logistik", "Versorger")),
    CHIPS("Chips und künstliche Intelligenz", 7,
            "\\bchips?\\b|chip-|halbleiter|semiconductor|künstliche(r|n)? intelligenz|\\bki\\b|\\bai\\b|artificial intelligence",
            "Neue Regeln oder Aufträge bei Chips bewegen Hersteller, Maschinenlieferanten und Betreiber von Rechenzentren gleichermaßen.",
            List.of("Halbleiter", "Computer und Geräte", "Elektronikbauteile", "Software", "Internet")),
    ECONOMY("Konjunktur und Preise", 6,
            "inflation|verbraucherpreis|teuerung|konjunktur|rezession|wirtschaftswachstum|arbeitsmarkt|arbeitslos|\\bbip\\b|\\bgdp\\b|\\bcpi\\b|unemployment|recession|economic growth|jobs report",
            "Läuft die Wirtschaft schlechter, spüren es Industrie, Autobauer und Handel zuerst; Versorger und Lebensmittel halten sich meist besser.",
            List.of("Maschinenbau", "Autohersteller", "Einzelhandel", "Chemie", "Versorger", "Lebensmittel")),
    GOVERNMENT("Wahlen und Regierungen", 6,
            "\\bwahl(en|kampf|sieg|ergebnis)?\\b|neuwahl|koalition|regierungskrise|misstrauensvotum|haushaltsstreit|\\bhaushalt\\b|schuldenbremse|shutdown|sondervermögen|konjunkturpaket"
                    + "|\\belections?\\b|parliament|senate|congress|budget (deal|bill)|spending bill",
            "Staatliche Ausgaben helfen Bau und Rüstung; unklare Mehrheiten bremsen meist Banken und alles, was auf Aufträge vom Staat wartet.",
            List.of("Bau und Baustoffe", "Luftfahrt und Rüstung", "Banken", "Eisenbahn", "Erneuerbare Energien")),
    RULES("Gesetze und Kartellrecht", 5,
            "kartell|regulierung|\\bgesetz|\\bverbot|digitalsteuer|eu-kommission|antitrust|regulat(ion|or)|\\bban(s|ned)?\\b",
            "Strengere Regeln treffen vor allem große Technologiefirmen, Banken und die Pharmabranche.",
            List.of("Internet", "Software", "Banken", "Pharma", "Zahlungsdienste")),
    SUPPLY("Lieferketten und Verkehr", 5,
            "lieferkette|lieferengp|rotes meer|\\bsuez|\\bhafen|\\bhäfen|hafenstreik|bahnstreik|supply chain|shipping|\\bports?\\b|red sea",
            "Stockt der Nachschub, verdienen Reedereien an höheren Frachtraten; Autobauer, Handel und Chemie warten auf Teile und Ware.",
            List.of("Transport und Logistik", "Autohersteller", "Einzelhandel", "Chemie", "Eisenbahn")),
    DISASTER("Unwetter und Naturkatastrophen", 4,
            "erdbeben|hurrikan|überschwemmung|hochwasser|waldbr(and|ände)|unwetter|earthquake|hurricane|\\bfloods?\\b|wildfire",
            "Große Schäden kosten zuerst die Versicherer; Baufirmen und Baustoffhändler bekommen danach mehr Aufträge.",
            List.of("Versicherungen", "Bau und Baustoffe", "Versorger")),
    HEALTH("Gesundheit und Arznei", 4,
            "arzneimittel|medikamentenpreis|pandemie|seuche|\\bvirus|impfstoff|drug pric|medicare|pandemic|vaccine",
            "Vorgaben für Arzneipreise drücken Pharmawerte; neue Zulassungen bewegen meist nur die einzelne Firma.",
            List.of("Pharma", "Biotechnologie", "Medizintechnik", "Krankenversicherer", "Gesundheitsdienste"));

    private final String title;
    private final int weight;
    private final Pattern words;
    private final String consequence;
    private final List<String> industries;

    WorldTheme(String title, int weight, String words, String consequence, List<String> industries) {
        this.title = title;
        this.weight = weight;
        this.words = Pattern.compile(words, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);
        this.consequence = consequence;
        this.industries = industries;
    }

    /** What the news are about, e.g. "Zölle und Handelsstreit". */
    String title() {
        return title;
    }

    /** How much such news usually move the markets. */
    int weight() {
        return weight;
    }

    /** Who feels it, in one or two sentences without a figure. */
    String consequence() {
        return consequence;
    }

    /** The industries concerned, as the company directory names them. */
    List<String> industries() {
        return industries;
    }

    /** What a headline is about; empty when its words name none of the themes. The heaviest theme wins. */
    static Optional<WorldTheme> of(String headline) {
        if (headline == null) return Optional.empty();
        for (WorldTheme theme : values()) if (theme.words.matcher(headline).find()) return Optional.of(theme);
        return Optional.empty();
    }
}
