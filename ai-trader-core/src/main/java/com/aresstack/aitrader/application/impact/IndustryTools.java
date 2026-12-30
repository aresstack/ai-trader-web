package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.impact.CountryIndustries.Country;
import com.aresstack.aitrader.application.impact.CountryIndustries.Firm;
import com.aresstack.aitrader.application.impact.CountryIndustries.Part;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.world.WorldCountries;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Which industries shape which countries, as a tool of the desk: the same the globe colours and its icons say. */
public final class IndustryTools {
    private static final String HONEST = "Die Anteile zählen Firmen nach ihrer groben Größe; Börsenwerte stecken nicht darin.";
    private static final int NAMES = 6;

    private final Supplier<CountryIndustries> industries;
    private final WorldCountries countries;

    private IndustryTools(Supplier<CountryIndustries> industries, WorldCountries countries) {
        this.industries = industries;
        this.countries = countries;
    }

    /** @param industries read when first asked for, on the thread of the question */
    public static void register(DeskToolbox toolbox, Supplier<CountryIndustries> industries, WorldCountries countries) {
        IndustryTools tools = new IndustryTools(industries, countries);
        toolbox.topic(ToolTopic.of("world", "which industries shape a country and where an industry is at home", "",
                "branche", "branchen", "industrie", "welches land", "welche länder", "autobauer", "halbleiter"));
        toolbox.register(new DeskTool("world_industries",
                "Which industries shape a country and in which countries an industry is strong, read from the large companies of 55 countries, "
                        + "as the globe shows it. With place: the country's industries, what it is known for compared with other countries, "
                        + "and its largest companies. With industry: the countries it is strongest in, with their companies. With both: that "
                        + "industry's companies in that country with their ISINs. With neither: what every country is known for.",
                List.of(new DeskTool.Parameter("place", "Country or region: German name or ISO code, e.g. Taiwan, DE, Europa.", DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("industry", "Industry or sector in German, e.g. Autos, Halbleiter, Pharma, Technologie.", DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("limit", "Most lines to return, default 12.", DeskTool.Kind.NUMBER, false)),
                given -> {
                    ToolArguments arguments = ToolArguments.of(given);
                    return DeskToolResult.text(tools.answer(arguments.text("place"), arguments.text("industry"), arguments.whole("limit", 12, 60)));
                }));
    }

    String answer(String placeText, String industryText, int lines) {
        WorldCountries.Place place = countries.place(placeText);
        if (!place.known()) return "Den Ort „" + placeText + "“ kenne ich nicht. Nenne ein Land (Name oder ISO-Code) oder eine Region.";
        CountryIndustries world = industries.get();
        Optional<IndustryChoice> choice = world.groups().named(industryText);
        if (choice.isEmpty() && !industryText.isBlank()) {
            return "Die Branche „" + industryText + "“ kenne ich nicht. Es gibt: " + String.join(", ", world.groups().labels()) + ".";
        }
        if (place.codes().size() == 1) return country(world, place, choice.orElse(null), lines);
        return choice.map(industry -> strongest(world, place, industry, lines)).orElseGet(() -> known(world, place));
    }

    // ── One country ─────────────────────────────────────────────

    private String country(CountryIndustries world, WorldCountries.Place place, IndustryChoice choice, int lines) {
        Country country = world.country(place.codes().iterator().next()).orElse(null);
        if (country == null) return "Für " + place.label() + " kennt das Programm keine Firmenliste. Was dort typisch ist, weiß es deshalb nicht.";
        String basis = "Grundlage: " + country.basis() + ", " + country.firms().size() + " Firmen. " + HONEST;
        if (choice != null) return firms(country, choice, lines, basis, world.usual(choice));
        StringBuilder text = new StringBuilder("Branchen ").append(countries.inside(country.code())).append('\n').append(basis).append('\n');
        if (!country.known()) text.append("Das sind zu wenige Firmen für eine Aussage über das Land.\n");
        else if (country.typical().isEmpty()) text.append("Keine Branche sticht gegenüber anderen Ländern heraus.\n");
        else text.append("Dafür ist das Land bekannt: ").append(country.typical().stream().limit(4).map(IndustryTools::compared).collect(Collectors.joining(", "))).append('\n');
        text.append("Alle Branchen: ").append(country.parts().stream().limit(lines)
                .map(part -> part.group().label() + " " + percent(part.percent()) + " (" + count(part.firms().size()) + ")").collect(Collectors.joining(", "))).append('\n');
        text.append("Größte Firmen: ").append(country.firms().stream().limit(lines).map(IndustryTools::described).collect(Collectors.joining(", ")));
        return text.toString();
    }

    private String firms(Country country, IndustryChoice choice, int lines, String basis, double usual) {
        List<Firm> firms = country.firms(choice);
        StringBuilder text = new StringBuilder(choice.label()).append(' ').append(countries.inside(country.code())).append('\n').append(basis).append('\n');
        if (firms.isEmpty()) return text.append("Unter den großen Firmen des Landes ist keine aus dieser Branche.").toString();
        text.append("Anteil an den großen Firmen des Landes: ").append(percent(country.percent(choice))).append(", im Durchschnitt aller Länder ")
                .append(percent(usual)).append('\n');
        for (Firm firm : firms.stream().limit(lines).toList()) {
            text.append("- ").append(described(firm)).append(firm.isin().isEmpty() ? "" : " [" + firm.isin() + "]").append('\n');
        }
        if (firms.size() > lines) text.append("… und ").append(firms.size() - lines).append(" weitere (limit erhöhen).\n");
        return text.append("Was gerade auf eine dieser Aktien wirkt: world_impact mit stock.").toString();
    }

    // ── Many countries ──────────────────────────────────────────

    private String strongest(CountryIndustries world, WorldCountries.Place place, IndustryChoice choice, int lines) {
        List<Country> strong = world.strongest(choice).stream().filter(country -> place.holds(country.code())).toList();
        StringBuilder text = new StringBuilder("Wo ").append(choice.label()).append(" zu Hause ist · ").append(place.everywhere() ? "ganze Welt" : place.label())
                .append("\nAnteil an den großen Firmen des Landes, im Durchschnitt aller Länder ").append(percent(world.usual(choice))).append(". ").append(HONEST).append('\n');
        if (strong.isEmpty()) return text.append("Unter den großen Firmen dieser Länder ist keine aus dieser Branche.").toString();
        int number = 0;
        for (Country country : strong.stream().limit(lines).toList()) {
            List<Firm> firms = country.firms(choice);
            text.append(++number).append(". ").append(countries.brief(country.code())).append(" ").append(percent(country.percent(choice)))
                    .append(" (").append(count(firms.size())).append("): ").append(names(firms)).append('\n');
        }
        if (strong.size() > lines) text.append("… und ").append(strong.size() - lines).append(" weitere Länder (limit erhöhen).\n");
        return text.append("Firmen eines Landes mit ISIN: world_industries mit place und industry.").toString();
    }

    private String known(CountryIndustries world, WorldCountries.Place place) {
        StringBuilder text = new StringBuilder("Wofür Länder bekannt sind · ").append(place.everywhere() ? "ganze Welt" : place.label())
                .append("\nVerglichen mit dem Durchschnitt aller Länder. ").append(HONEST).append('\n');
        for (Country country : world.countries()) {
            if (!place.holds(country.code()) || country.typical().isEmpty()) continue;
            text.append(countries.brief(country.code())).append(": ").append(country.typical().stream().limit(3)
                    .map(part -> part.group().label() + " " + percent(part.percent())).collect(Collectors.joining(", "))).append('\n');
        }
        return text.append("Ein Land genauer: world_industries mit place.").toString();
    }

    // ── Words ───────────────────────────────────────────────────

    private static String compared(Part part) {
        return part.group().label() + " (" + percent(part.percent()) + ", im Durchschnitt aller Länder " + percent(part.usual()) + ")";
    }

    private static String described(Firm firm) {
        return firm.name() + (firm.industry().isEmpty() ? "" : " (" + firm.industry() + ")");
    }

    private static String names(List<Firm> firms) {
        return firms.stream().limit(NAMES).map(Firm::name).collect(Collectors.joining(", ")) + (firms.size() > NAMES ? " und " + (firms.size() - NAMES) + " weitere" : "");
    }

    private static String count(int firms) {
        return firms == 1 ? "1 Firma" : firms + " Firmen";
    }

    private static String percent(double value) {
        return value > 0 && value < 1 ? "unter 1 %" : Math.round(value) + " %";
    }
}
