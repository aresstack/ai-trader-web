package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.domain.events.EventDetails;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * What economic figures are called in German, how much they move the markets, and what a surprise usually means.
 * The sources name them in English and list dozens a week; a report names the few that matter.
 */
final class EconomicNames {
    /** What a figure measures, which decides how a surprise is read. */
    enum Sort {
        /** Prices: more than expected keeps interest rates high. */
        PRICES("Kommen sie höher als erwartet, geraten Aktien meist unter Druck, weil niedrigere Zinsen dann in die Ferne rücken.",
                "Kommt er höher als erwartet, geraten Aktien meist unter Druck, weil niedrigere Zinsen dann in die Ferne rücken.",
                "Kommt sie höher als erwartet, geraten Aktien meist unter Druck, weil niedrigere Zinsen dann in die Ferne rücken."),
        /** Jobs: strong figures are good for companies and keep interest rates high. */
        JOBS("Starke Zahlen sprechen für die Wirtschaft, dämpfen aber die Hoffnung auf niedrigere Zinsen."),
        /** Output, orders, sales. */
        GROWTH("Gute Zahlen helfen vor allem Industrie, Banken und Handel."),
        /** Surveys about the mood. */
        MOOD("Die Umfrage zeigt früh, ob Firmen und Verbraucher wieder mehr oder weniger ausgeben wollen."),
        /** A central bank decides. */
        RATES("Neben der Entscheidung zählt vor allem, was die Notenbank über die nächsten Monate sagt."),
        OIL("Sinkende Lager stützen den Ölpreis, volle Lager drücken ihn."),
        OTHER("");

        private final String[] meanings;

        Sort(String... meanings) {
            this.meanings = meanings;
        }

        /** What a surprise usually means, worded for the figure's grammatical form; empty when nothing general can be said. */
        String meaning(Form form) {
            return meanings[Math.min(form == Form.PLURAL ? 0 : form == Form.MALE ? 1 : 2, meanings.length - 1)];
        }
    }

    /** How the name bends: "die Verbraucherpreise", "der Index", "die Quote", "das Produkt". */
    enum Form {
        PLURAL("die"), MALE("der"), FEMALE("die"), NEUTER("das");

        private final String article;

        Form(String article) {
            this.article = article;
        }

        String article() {
            return article;
        }
    }

    /**
     * @param name   German name without article, e.g. "US-Verbraucherpreise"
     * @param weight how much it moves the markets: 10 for the few everybody waits for, 0 for the rest
     */
    record Name(String name, Form form, Sort sort, int weight) {
        /** "die US-Verbraucherpreise". */
        String withArticle() {
            return form.article() + " " + name;
        }

        /** "kommen" or "kommt". */
        String comes() {
            return form == Form.PLURAL ? "kommen" : "kommt";
        }
    }

    private record Rule(Pattern title, Name name) {
    }

    private static final List<Rule> UNITED_STATES = List.of(
            rule("nonfarm payrolls|non-farm payrolls", "US-Arbeitsmarktbericht", Form.MALE, Sort.JOBS, 10),
            rule("fed interest rate|fomc (rate|interest)|federal funds rate|fed rate decision", "Zinsentscheid der US-Notenbank", Form.MALE, Sort.RATES, 10),
            rule("core cpi yoy|core inflation rate yoy|cpi ex.*yoy", "US-Kerninflation", Form.FEMALE, Sort.PRICES, 9),
            rule("(cpi|inflation rate|consumer price index).*yoy|^cpi$|^consumer price index$", "US-Inflationsrate", Form.FEMALE, Sort.PRICES, 10),
            rule("(cpi|inflation rate|consumer price index).*mom", "US-Verbraucherpreise zum Vormonat", Form.PLURAL, Sort.PRICES, 8),
            rule("core pce", "US-Preisindex PCE ohne Energie und Nahrung", Form.MALE, Sort.PRICES, 9),
            rule("pce", "US-Preisindex PCE", Form.MALE, Sort.PRICES, 8),
            rule("ppi|producer price", "US-Erzeugerpreise", Form.PLURAL, Sort.PRICES, 7),
            rule("unemployment rate", "US-Arbeitslosenquote", Form.FEMALE, Sort.JOBS, 9),
            rule("average hourly earnings", "US-Stundenlöhne", Form.PLURAL, Sort.PRICES, 6),
            rule("adp", "US-Arbeitsmarktdaten von ADP", Form.PLURAL, Sort.JOBS, 6),
            rule("jolts", "offenen Stellen in den USA", Form.PLURAL, Sort.JOBS, 6),
            rule("initial jobless claims", "US-Anträge auf Arbeitslosenhilfe", Form.PLURAL, Sort.JOBS, 5),
            rule("retail sales mom|^retail sales$", "US-Einzelhandelsumsätze", Form.PLURAL, Sort.GROWTH, 7),
            rule("gdp growth|gross domestic product|^gdp", "US-Wirtschaftswachstum", Form.NEUTER, Sort.GROWTH, 8),
            rule("ism manufacturing pmi", "ISM-Index der US-Industrie", Form.MALE, Sort.MOOD, 7),
            rule("ism (services|non-manufacturing).*pmi", "ISM-Index der US-Dienstleister", Form.MALE, Sort.MOOD, 7),
            rule("fomc minutes", "Protokoll der US-Notenbank", Form.NEUTER, Sort.RATES, 7),
            rule("michigan.*(sentiment|consumer)", "Verbraucherstimmung der Uni Michigan", Form.FEMALE, Sort.MOOD, 5),
            rule("cb consumer confidence|consumer confidence", "US-Verbrauchervertrauen", Form.NEUTER, Sort.MOOD, 6),
            rule("durable goods orders mom|^durable goods orders$", "US-Aufträge für langlebige Güter", Form.PLURAL, Sort.GROWTH, 6),
            rule("industrial production mom|^industrial production$", "US-Industrieproduktion", Form.FEMALE, Sort.GROWTH, 5),
            rule("chicago pmi", "Einkaufsmanagerindex aus Chicago", Form.MALE, Sort.MOOD, 4),
            rule("(empire|ny empire).*state", "Industrie-Index aus New York", Form.MALE, Sort.MOOD, 4),
            rule("philadelphia fed", "Industrie-Index aus Philadelphia", Form.MALE, Sort.MOOD, 4),
            rule("s&p global.*pmi|flash.*pmi", "Einkaufsmanagerindex für die USA", Form.MALE, Sort.MOOD, 4),
            rule("eia crude oil stocks|crude oil inventories|crude oil stocks change", "US-Öllagerbestände", Form.PLURAL, Sort.OIL, 4),
            rule("new home sales", "Verkäufe neuer Häuser in den USA", Form.PLURAL, Sort.GROWTH, 4),
            rule("existing home sales", "Verkäufe bestehender Häuser in den USA", Form.PLURAL, Sort.GROWTH, 4),
            rule("housing starts", "US-Baubeginne", Form.PLURAL, Sort.GROWTH, 4),
            rule("building permits", "US-Baugenehmigungen", Form.PLURAL, Sort.GROWTH, 4),
            rule("personal spending", "US-Konsumausgaben", Form.PLURAL, Sort.GROWTH, 5),
            rule("fed .*speech|speaks|testimony", "", Form.FEMALE, Sort.RATES, 0));

    /** German and European figures already carry German names; only their weight has to be judged. */
    private static final List<Rule> EUROPE = List.of(
            rule("zinsentscheid|geldpolitische sitzung|leitzins", "", Form.MALE, Sort.RATES, 10),
            rule("verbraucherpreis|inflationsrate|\\bvpi\\b|\\bhvpi\\b", "", Form.PLURAL, Sort.PRICES, 8),
            rule("erzeugerpreis|großhandelspreis|importpreis", "", Form.PLURAL, Sort.PRICES, 4),
            rule("ifo", "", Form.MALE, Sort.MOOD, 8),
            rule("zew", "", Form.PLURAL, Sort.MOOD, 7),
            rule("gfk|konsumklima", "", Form.NEUTER, Sort.MOOD, 5),
            rule("geschäftsklima", "", Form.NEUTER, Sort.MOOD, 7),
            rule("einkaufsmanager|\\bpmi\\b", "", Form.MALE, Sort.MOOD, 6),
            rule("bruttoinlandsprodukt|\\bbip\\b", "", Form.NEUTER, Sort.GROWTH, 8),
            rule("industrieproduktion|produktion im produzierenden|produktionsindex", "", Form.FEMALE, Sort.GROWTH, 6),
            rule("auftragseing", "", Form.MALE, Sort.GROWTH, 6),
            rule("einzelhandel", "", Form.MALE, Sort.GROWTH, 5),
            rule("arbeitslos|arbeitsmarkt|erwerbst", "", Form.PLURAL, Sort.JOBS, 6),
            rule("preisindex", "", Form.MALE, Sort.PRICES, 7),
            rule("außenhandel|ausfuhr|export", "", Form.MALE, Sort.GROWTH, 4));

    private EconomicNames() {
    }

    private static Rule rule(String title, String name, Form form, Sort sort, int weight) {
        return new Rule(Pattern.compile(title, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE), new Name(name, form, sort, weight));
    }

    /**
     * The German name of a figure and its weight; empty when it is not one a report would name.
     *
     * @param title   the source's name of the figure
     * @param country ISO code of the country it is about, e.g. "US"
     */
    static Optional<Name> of(String title, String country) {
        String text = title == null ? "" : title.strip();
        if (text.isEmpty()) return Optional.empty();
        if ("US".equals(country)) {
            for (Rule rule : UNITED_STATES) {
                if (rule.title().matcher(text).find()) return rule.name().weight() == 0 ? Optional.empty() : Optional.of(rule.name());
            }
        }
        for (Rule rule : EUROPE) {
            if (rule.title().matcher(text).find()) {
                Name name = rule.name();
                return Optional.of(new Name(text, form(text, name.form()), name.sort(), name.weight()));
            }
        }
        return Optional.empty();
    }

    /** The article a German title takes, by its last word before a bracket, or the usual one of its rule. */
    private static Form form(String title, Form usual) {
        String head = title.replaceAll("\\(.*", "").strip().toLowerCase(Locale.GERMAN);
        String word = head.isEmpty() ? "" : head.split("[ ,]")[0];
        if (word.endsWith("preise") || word.endsWith("zahlen") || word.endsWith("erwartungen") || word.endsWith("umsätze") || word.endsWith("daten")) return Form.PLURAL;
        if (word.endsWith("index") || word.endsWith("bericht") || word.endsWith("entscheid") || word.endsWith("eingang") || word.endsWith("umsatz")) return Form.MALE;
        if (word.endsWith("klima") || word.endsWith("produkt") || word.endsWith("vertrauen") || word.endsWith("wachstum")) return Form.NEUTER;
        if (word.endsWith("quote") || word.endsWith("rate") || word.endsWith("produktion") || word.endsWith("sitzung") || word.endsWith("stimmung")) return Form.FEMALE;
        return usual;
    }

    /** With the decimals the source states: "3,0" says more than "3" beside "3,1". */
    private static String number(java.math.BigDecimal value) {
        String text = BriefingText.number(value, 3);
        int decimals = Math.min(3, Math.max(0, value.scale()));
        int comma = text.indexOf(',');
        int shown = comma < 0 ? 0 : text.length() - comma - 1;
        return decimals <= shown ? text : text + (comma < 0 ? "," : "") + "0".repeat(decimals - shown);
    }

    /** One value with its unit, e.g. "3,1 %", "150 Tsd.", "4,2 Mrd. $". */
    static String value(EventDetails.Reading reading) {
        if (reading == null) return "";
        String unit = reading.unit();
        String number = number(reading.value());
        String shown = switch (unit.replace(" ", "").toLowerCase(Locale.ROOT)) {
            case "" -> number;
            case "%" -> number + " %";
            case "k", "tsd." -> number + " Tsd.";
            case "m", "million", "mio." -> number + " Mio.";
            case "b", "billion", "mrd." -> number + " Mrd.";
            case "$k" -> number + " Tsd. $";
            case "$m", "$million" -> number + " Mio. $";
            case "$b", "$billion" -> number + " Mrd. $";
            case "$" -> number + " $";
            case "punkte", "points" -> number + " Punkte";
            default -> number + " " + unit;
        };
        return DailyText.tied(shown);
    }
}
