package com.aresstack.aitrader.application.today.cards;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A figure, decision or speech that moves the markets, in words a private investor knows. The calendar's sources name
 * them in English ("Core Inflation Rate YoY") or in the language of the statistics office ("Index der
 * Erzeugerpreise gewerblicher Produkte").
 *
 * @param name    what it is called on the page
 * @param weight  how much markets react to it, 0 to 100, if it comes from the United States
 * @param placed  whether the country is added: "Inflation in Deutschland", but "ifo-Geschäftsklima"
 * @param meaning what it tells and why it counts, in one or two sentences
 */
record EconomicFigure(String name, double weight, boolean placed, String meaning, Pattern words) {
    private static final String RATE = "Der wichtigste Termin für die Börsen: Höhere Zinsen verteuern Kredite und drücken auf Aktien, niedrigere helfen ihnen.";
    private static final String TALK = "Hinweise auf den Kurs der nächsten Monate bewegen Zinsen, Währungen und Aktien.";
    private static final String INFLATION = "Wie stark die Preise gestiegen sind. Liegt sie über der Erwartung, werden Zinssenkungen unwahrscheinlicher und Aktien fallen oft.";
    private static final String MOOD = "Eine Umfrage bei Unternehmen. Über 50 wächst die Wirtschaft, darunter schrumpft sie.";
    private static final String HOUSES = "Der Wohnungsbau reagiert früh auf die Zinsen und zeigt, wohin die Wirtschaft läuft.";

    /** The first that fits counts, so the special ones stand before the general ones. */
    private static final List<EconomicFigure> ALL = List.of(
            of("Pressekonferenz der US-Notenbank", 90, false, TALK, "\\bfed press conference|fomc press conference|pressekonferenz.*\\bfed\\b"),
            of("Prognosen der US-Notenbank", 72, false, "Womit die Notenbank bei Zinsen, Inflation und Wachstum rechnet.", "fomc economic projections|interest rate projection"),
            of("Protokoll der US-Notenbank", 58, false, TALK, "fomc minutes|\\bfed\\b.*(minutes|protokoll)|fomc-protokoll"),
            of("Zinsentscheid der US-Notenbank", 100, false, RATE, "\\bfed\\b.*(rate decision|interest rate|zins)|fomc (statement|rate)|zinsentscheid.*(\\bfed\\b|fomc|us-notenbank)"),
            of("Rede an der Spitze der US-Notenbank", 62, false, TALK, "fed chair|powell"),
            of("Konjunkturbericht der US-Notenbank", 34, false, "Wie die Unternehmen in den Regionen der USA die Lage sehen.", "beige book"),
            of("Rede aus der US-Notenbank", 15, false, TALK, "\\bfed\\b.*(speech|testimony|rede)"),
            of("Pressekonferenz der EZB", 88, false, TALK, "ecb press conference|(ezb.*pressekonferenz|pressekonferenz.*ezb)"),
            of("Zinsentscheid der EZB", 98, false, RATE, "ecb.*(rate decision|interest rate)|deposit facility|main refinancing|zinsentscheid.*ezb|ezb.*(zins|ratssitzung)"),
            of("Rede an der Spitze der EZB", 50, false, TALK, "lagarde|ecb president"),
            of("Zinsentscheid", 80, true, RATE, "interest rate decision|\\bboe\\b.*decision|\\bboj\\b.*decision|loan prime rate|zinsentscheid|leitzins"),
            of("Treffen der Ölländer (OPEC)", 55, false, "Beschlüsse über die Fördermenge bewegen den Ölpreis und die Aktien der Ölkonzerne.", "\\bopec"),

            of("Stellen laut ADP", 42, true, "Neue Stellen in der Privatwirtschaft, zwei Tage vor dem amtlichen Arbeitsmarktbericht.", "\\badp\\b"),
            of("Arbeitsmarktbericht", 79, true, "Wie viele Stellen in einem Monat entstanden sind, der wichtigste Konjunkturtermin des Monats. Viele neue Stellen heißen: gute Wirtschaft, aber spätere Zinssenkungen.",
                    "non[ -]?farm payrolls$|non[ -]?farm payrolls (prel|final)|arbeitsmarktbericht|beschäftigung außerhalb"),
            of("Löhne", 50, true, "Steigen die Löhne schnell, bleibt die Inflation hoch.", "hourly earnings|employment cost|\\bwages?\\b|arbeitskosten|reallöhne|reallohn|tarifverdienst|löhne"),
            of("Arbeitslosenquote", 60, true, "Der Anteil der Menschen ohne Arbeit. Steigt er deutlich, kühlt die Wirtschaft ab.", "^unemployment rate|arbeitslosenquote"),
            of("Anträge auf Arbeitslosenhilfe", 46, true, "Wie viele Menschen in einer Woche arbeitslos geworden sind, das schnellste Zeichen für eine Abkühlung.", "initial jobless claims|erstanträge"),
            of("Offene Stellen", 46, true, "Viele offene Stellen heißen, dass Unternehmen mit Wachstum rechnen.", "jolts? job openings|\\bjolts?\\b|offene stellen"),
            of("Arbeitsmarkt", 45, true, "Wie viele Menschen Arbeit haben oder suchen.", "^arbeitslose|arbeitslosenzahl|arbeitsmarkt|erwerbstätig"),

            of("Kerninflation (PCE)", 72, true, "Das Maß, nach dem sich die US-Notenbank richtet, ohne Energie und Lebensmittel.", "core pce"),
            of("Inflation (PCE)", 66, true, INFLATION, "pce price|\\bpce\\b"),
            of("Erwartete Inflation", 35, true, "Mit welcher Inflation die Verbraucher rechnen.", "inflation expectation|inflationserwartung"),
            of("Kerninflation", 73, true, "Die Inflation ohne Energie und Lebensmittel, deren Preise stark schwanken. Notenbanken achten auf sie besonders.",
                    "core (inflation|cpi|consumer)|kernrate|kerninflation"),
            of("Erzeugerpreise", 50, true, "Was Hersteller für ihre Waren verlangen; oft ein Vorbote der Inflation.", "\\bppi\\b|producer price|erzeugerpreis"),
            of("Großhandelspreise", 26, true, "Preise im Großhandel, ein früher Hinweis auf die Inflation.", "großhandelspreis|wholesale price"),
            of("Einfuhrpreise", 24, true, "Was eingeführte Waren kosten.", "import price|einfuhrpreis|außenhandelspreis"),
            of("Inflation", 76, true, INFLATION, "inflation rate|\\bcpi\\b|consumer price|verbraucherpreis|\\bhvpi\\b|\\bhicp\\b|inflationsrate|^inflation"),

            of("Industrie-Umfrage (ISM)", 55, true, MOOD, "ism manufacturing pmi|ism.*(industrie|verarbeitend)"),
            of("Dienstleister-Umfrage (ISM)", 55, true, MOOD, "ism (non-manufacturing|services) pmi|ism.*dienstleist"),
            of("Umfrage bei Einkaufsmanagern", 43, true, MOOD, "(s&p global|hcob|markit|nbs|caixin|ratingdog|jibun).*pmi|einkaufsmanager|(manufacturing|services|composite) pmi flash"),
            of("Umfrage bei Einkaufsmanagern in Chicago", 34, false, MOOD, "chicago pmi"),
            of("Industrie-Umfrage in New York", 36, false, "Wie Industriefirmen im Staat New York ihre Lage sehen. Über null wächst das Geschäft.", "empire state"),
            of("Industrie-Umfrage in Philadelphia", 36, false, "Wie Industriefirmen in der Region Philadelphia ihre Lage sehen. Über null wächst das Geschäft.", "philadelphia fed manufacturing index|philly fed"),
            of("ifo-Geschäftsklima", 64, false, "Die wichtigste Umfrage bei deutschen Unternehmen. Steigt sie, geht es der Wirtschaft bald besser.", "\\bifo\\b|geschäftsklima|business climate"),
            of("ZEW-Umfrage", 56, false, "Was Finanzfachleute von der deutschen Wirtschaft in den nächsten sechs Monaten erwarten.", "\\bzew\\b"),
            of("Stimmung der Verbraucher", 45, true, "Zuversichtliche Verbraucher geben mehr aus; davon lebt vor allem die US-Wirtschaft.",
                    "michigan consumer sentiment|consumer confidence|verbrauchervertrauen|konsumklima|\\bgfk\\b"),

            of("Wirtschaftswachstum", 63, true, "Um wie viel die Wirtschaft gewachsen ist (Bruttoinlandsprodukt).", "gdp growth|\\bgdp\\b(?!.*(price|sales|now|capital))|\\bbip\\b|bruttoinlandsprodukt"),
            of("Umsätze im Einzelhandel", 53, true, "Wie viel die Verbraucher ausgeben.", "retail sales|einzelhandel"),
            of("Einkommen und Ausgaben", 36, true, "Wie viel die Verbraucher einnehmen und ausgeben.", "personal (income|spending)"),
            of("Bestellungen langlebiger Güter", 44, true, "Bestellungen von Maschinen, Autos und Flugzeugen; sie zeigen, ob Unternehmen investieren.", "durable goods"),
            of("Aufträge der Industrie", 40, true, "Mehr Aufträge heute heißen mehr Produktion in den nächsten Monaten.", "factory orders|auftragseingang"),
            of("Industrieproduktion", 40, true, "Wie viel die Industrie hergestellt hat.", "industrial production|industrieproduktion|produktion im produzierenden|produktionsindex"),
            of("Außenhandel", 31, true, "Ausfuhren und Einfuhren.", "balance of trade|trade balance|außenhandel|ausfuhren|goods trade|\\bexports?\\b|\\bimports?\\b"),
            of("Ölvorräte der USA", 34, false, "Sinken die Lager stärker als erwartet, steigt oft der Ölpreis.", "eia crude oil stocks|crude oil inventories"),
            of("Baubeginne", 31, true, HOUSES, "housing starts"),
            of("Baugenehmigungen", 31, true, HOUSES, "building permits(?! mom)|baugenehmigung"),
            of("Verkäufe neuer Häuser", 31, true, HOUSES, "new home sales"),
            of("Verkäufe bestehender Häuser", 31, true, HOUSES, "existing home sales|pending home sales"),
            of("Hauspreise", 26, true, HOUSES, "home price|häuserpreis|case-shiller"),
            of("Insolvenzen", 24, true, "Wie viele Unternehmen zahlungsunfähig geworden sind.", "insolvenz"));

    private static EconomicFigure of(String name, double weight, boolean placed, String meaning, String words) {
        return new EconomicFigure(name, weight, placed, meaning, Pattern.compile(words, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
    }

    /** The figure a source's title means; empty for one that moves no market. */
    static Optional<EconomicFigure> of(String title) {
        String text = title == null ? "" : title.strip();
        return ALL.stream().filter(figure -> figure.words().matcher(text).find()).findFirst();
    }

    /** With the country, e.g. "Inflation im Euroraum". */
    String in(String country) {
        return placed ? name + " " + place(country) : name;
    }

    /** How much of its weight a figure keeps when it does not come from the United States. */
    static double reach(String country) {
        return switch (place(country)) {
            case "in den USA" -> 1;
            case "in Deutschland", "im Euroraum" -> 0.85;
            case "in China" -> 0.72;
            case "in Japan", "in Großbritannien" -> 0.5;
            default -> 0.3;
        };
    }

    /** "in den USA", whichever way the source writes the country. */
    static String place(String country) {
        String name = country == null ? "" : country.strip();
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "usa", "us", "united states", "vereinigte staaten" -> "in den USA";
            case "de", "deutschland", "germany" -> "in Deutschland";
            case "eurozone", "euroraum", "euroland", "euro area", "ea", "eu", "europäische union" -> "im Euroraum";
            case "cn", "china" -> "in China";
            case "jp", "japan" -> "in Japan";
            case "gb", "uk", "großbritannien", "vereinigtes königreich", "united kingdom" -> "in Großbritannien";
            case "ch", "schweiz" -> "in der Schweiz";
            case "niederlande" -> "in den Niederlanden";
            case "" -> "";
            default -> "in " + name;
        };
    }
}
