package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CountryIndustries;
import com.aresstack.aitrader.application.world.WorldCountries;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** What is to be seen on the globe, in words for whoever has turned it and cannot look at it. */
final class GlobeWords {
    /** So many countries of a region are told with what the map says about them, and so many homes of an industry. */
    private static final int COUNTRIES = 12, HOMES = 8;

    private GlobeWords() {
    }

    /**
     * @param filter  what the events beside the globe are narrowed to
     * @param running how many running events pass
     * @param trades  the industries of the countries; null while they are being read
     */
    static String of(GlobePane pane, WorldFilter filter, long running, IndustryMap trades, WorldCountries countries) {
        GlobeView globe = pane.globe();
        StringBuilder text = new StringBuilder("Auf der Weltkugel: ");
        String country = globe.selectedKey();
        Set<String> marked = globe.marked();
        String place = !country.isEmpty() ? globe.name(country) : !globe.pins().isEmpty() ? globe.pins().get(0).name()
                : marked.isEmpty() ? "" : region(marked, filter, countries);
        text.append(place.isEmpty() ? "die ganze Welt, kein Land gewählt" : place).append('.');
        if (filter.place().isEmpty()) {
            if (!place.isEmpty()) text.append(" Hervorgehoben, nicht angeklickt: Die Vorgänge daneben sind nicht eingegrenzt.");
        } else {
            text.append(" Die Vorgänge daneben sind auf ").append(filter.place()).append(" eingegrenzt, ")
                    .append(running == 0 ? "keiner läuft." : running == 1 ? "einer läuft." : running + " laufen.");
        }
        if (!globe.arcs().shown().home().isEmpty()) text.append('\n').append(business(globe.arcs().shown(), running, countries));
        text.append("\nKarte „").append(pane.mode().label()).append("“: ").append(pane.mode().hint()).append('.');
        if (pane.mode() == GlobePane.Mode.CASES && !pane.about().isEmpty()) text.append(" Kräftig gefärbt: ").append(pane.about()).append('.');
        if (pane.wanted() != pane.mode()) {
            text.append(" „").append(pane.wanted().label()).append("“ geht gerade nicht. ").append(pane.reason(pane.wanted())).append('.');
        }
        if (!pane.time().live()) text.append("\nGezeigter Zeitpunkt: ").append(pane.moment()).append('.');
        if (trades != null && filter.industry() != null) text.append('\n').append(homes(trades, filter, countries));
        if (!country.isEmpty()) text.append("\nKasten des Landes:\n").append(lines(globe.lines(country)));
        else if (!marked.isEmpty()) text.append('\n').append(each(globe, marked));
        return text.toString().stripTrailing();
    }

    /** Where the share the window is about sells and buys, as the arcs show it. */
    private static String business(GlobeArcs.Company share, long running, WorldCountries countries) {
        return "Es geht um " + share.name() + " (Sitz " + countries.brief(share.home()) + "). " + (share.ways().isEmpty() ? "Weitere Umsatz- oder Lieferländer sind nicht hinterlegt."
                : "Bögen führen zu: " + share.ways().stream().map(GlobeArcs.Way::text).collect(Collectors.joining(", ")) + ".")
                + (running == 0 ? " Gerade trifft sie kein laufender Vorgang." : " Daneben stehen nur die Vorgänge, die sie treffen: " + running + ".");
    }

    private static String region(Set<String> marked, WorldFilter filter, WorldCountries countries) {
        if (filter.codes().equals(marked)) return filter.place();
        return countries.areas().stream().filter(area -> area.spot() == null && area.codes().equals(marked)).map(WorldCountries.Place::label).findFirst()
                .orElseGet(() -> marked.stream().map(countries::name).sorted().limit(COUNTRIES).collect(Collectors.joining(", ")));
    }

    /** What the map says about the countries that are marked together; those it says nothing about are only counted. */
    private static String each(GlobeView globe, Set<String> marked) {
        List<String> told = marked.stream().sorted(Comparator.comparing(globe::name)).filter(code -> !globe.hint(code).isEmpty())
                .map(code -> globe.name(code) + ": " + globe.hint(code)).toList();
        int silent = marked.size() - told.size();
        StringBuilder text = new StringBuilder(marked.size() + (marked.size() == 1 ? " Land" : " Länder") + " hervorgehoben.");
        told.stream().limit(COUNTRIES).forEach(line -> text.append("\n- ").append(line));
        if (told.size() > COUNTRIES) text.append("\n… und ").append(told.size() - COUNTRIES).append(" weitere mit Angaben.");
        if (silent > 0 && silent < marked.size()) text.append("\nOhne Angaben auf dieser Karte: ").append(silent).append('.');
        else if (silent > 0) text.append(" Diese Karte sagt zu keinem davon etwas.");
        return text.toString();
    }

    private static String homes(IndustryMap trades, WorldFilter filter, WorldCountries countries) {
        List<CountryIndustries.Country> strongest = trades.world().strongest(filter.industry().choice());
        return "Branche " + filter.industry().choice().label() + ", Anteil an den großen Firmen des Landes: " + (strongest.isEmpty() ? "kein Land"
                : strongest.stream().limit(HOMES).map(country -> countries.brief(country.code()) + " " + IndustryMap.percent(country.percent(filter.industry().choice())))
                .collect(Collectors.joining(", "))) + ".";
    }

    /** The card of a country, one paragraph per heading. */
    private static String lines(List<CountryCard.Line> lines) {
        StringBuilder text = new StringBuilder();
        List<String> part = new ArrayList<>();
        for (CountryCard.Line line : lines) {
            if (line instanceof CountryCard.Heading heading) {
                end(text, part);
                text.append(heading.text()).append(": ");
                continue;
            }
            part.add(switch (line) {
                case CountryCard.Place place -> place.name() + ", " + place.session() + ", " + place.time();
                case CountryCard.Row row -> row.text() + (row.note().isEmpty() ? "" : " (" + row.note() + ")");
                case CountryCard.Bar bar -> bar.text() + " " + bar.value() + (bar.strong() ? " (kennzeichnend)" : "");
                case CountryCard.Share share -> share.name() + (share.detail().isEmpty() ? "" : ", " + share.detail()) + (share.move().isEmpty() ? "" : ", " + share.move());
                case CountryCard.Note note -> note.text();
                case CountryCard.Heading heading -> heading.text();
            });
        }
        end(text, part);
        return text.toString();
    }

    private static void end(StringBuilder text, List<String> part) {
        if (!part.isEmpty()) text.append(String.join("; ", part)).append('\n');
        part.clear();
    }
}
