package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CaseMoves;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.CountryIndustries;
import com.aresstack.aitrader.application.impact.CountryIndustries.Country;
import com.aresstack.aitrader.application.impact.CountryIndustries.Firm;
import com.aresstack.aitrader.application.impact.CountryIndustries.Part;
import com.aresstack.aitrader.application.impact.IndustryChoice;
import com.aresstack.aitrader.application.impact.IndustryDay;
import com.aresstack.aitrader.application.impact.WorldImpact.Own;
import demo.ui.fx.ui.IndustryIcons;

import java.awt.Color;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The industries of the countries as the globe shows them. Without a chosen one every country carries the signs of what it
 * is known for; with one the countries are coloured by how much of their large companies it is, and carry what its shares
 * did on the newest day. Countries whose companies nobody lists are left out of it and say so.
 */
final class IndustryMap implements MapLayer {
    /** What a line of a country's card leads to: another industry on the globe, the rest of a list, or a company. */
    static final String INDUSTRY = "industry:", MORE = "more:", FIRM = "firm:";
    private static final int ICONS = 3, NAMES = 3, BARS = 6, FIRMS = 8, MOST_FIRMS = 40;
    private static final Color WEAK = new Color(0x2f, 0x66, 0x8c), STRONG = new Color(0xb4, 0xe8, 0xff);
    /** Greyer than land: about these countries nothing is known. */
    private static final Color UNLISTED = new Color(0x27, 0x2c, 0x33);

    private final CountryIndustries world;
    private final Predicate<Firm> reachable;
    private final Supplier<LocalDate> today;
    /** The countries with enough companies to speak of, the largest economies first as far as their companies tell. */
    private final List<Country> countries;
    /** Null while no industry is chosen. */
    private IndustryChoice choice;
    private Map<String, Double> shares = Map.of();
    private double most;
    private CaseMoves.Reaction prices;
    private List<Company> own = List.of();
    /** The lists of the card the user wants to see whole, by their headings. */
    private final Set<String> whole = new HashSet<>();
    /** What is known about the way to a company's share since the user has clicked it. */
    private final Map<Firm, String> remarks = new HashMap<>();

    /**
     * @param reachable whether a click on a company finds a security
     * @param today     the running day where the user is
     */
    IndustryMap(CountryIndustries world, Predicate<Firm> reachable, Supplier<LocalDate> today) {
        this.world = world;
        this.reachable = reachable;
        this.today = today;
        countries = world.countries().stream().filter(Country::known).sorted(Comparator.comparingInt(IndustryMap::weight).reversed()).toList();
    }

    private static int weight(Country country) {
        return country.firms().stream().mapToInt(Firm::weight).sum();
    }

    CountryIndustries world() {
        return world;
    }

    /** @param wanted null for every industry */
    void choose(IndustryChoice wanted) {
        choice = wanted;
        Map<String, Double> next = new HashMap<>();
        if (wanted != null) for (Country country : countries) next.put(country.code(), country.percent(wanted));
        shares = next;
        most = next.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
    }

    Optional<IndustryChoice> choice() {
        return Optional.ofNullable(choice);
    }

    /** What the shares did lately; null while that is not known or another moment is shown. */
    void prices(CaseMoves.Reaction reaction) {
        prices = reaction;
    }

    void own(Collection<Own> shares) {
        own = shares.stream().map(Own::company).toList();
    }

    /** Says on the line of a company how the search for its share goes; empty for nothing. */
    void remark(Firm firm, String text) {
        if (text.isEmpty()) remarks.remove(firm);
        else remarks.put(firm, text);
    }

    /** Shows a list of the card whole, or only its largest again. @param id of the line that was clicked */
    void more(String id) {
        String list = id.substring(MORE.length());
        if (!whole.remove(list)) whole.add(list);
    }

    // ── The map ─────────────────────────────────────────────────

    @Override public Color colour(String code) {
        Double share = shares.get(code);
        if (world.country(code).filter(Country::known).isEmpty()) return UNLISTED;
        if (choice == null || share == null || share <= 0 || most <= 0) return null;
        // The square root keeps a country with a tenth of the largest share visible beside it.
        double strength = Math.sqrt(Math.min(1, share / most));
        return new Color(mix(WEAK.getRed(), STRONG.getRed(), strength), mix(WEAK.getGreen(), STRONG.getGreen(), strength),
                mix(WEAK.getBlue(), STRONG.getBlue(), strength));
    }

    private static int mix(int from, int to, double share) {
        return (int) Math.round(from + (to - from) * share);
    }

    @Override public List<GlobeSigns.Sign> signs() {
        if (choice == null) {
            return countries.stream().map(country -> new GlobeSigns.Sign(country.code(), "",
                    known(country, ICONS).stream().map(part -> IndustryIcons.of(part.group())).toList(), "icons")).toList();
        }
        // Where the industry weighs most its move says most.
        return countries.stream().filter(country -> shares.get(country.code()) > 0)
                .sorted(Comparator.comparingInt((Country country) -> country.firms(choice).stream().mapToInt(Firm::weight).sum()).reversed())
                .flatMap(country -> day(country.firms(choice)).stream().map(day -> MapLayer.move(country.code(), day.percent()))).toList();
    }

    /** What a country is known for; where nothing stands out, its largest industries. */
    private static List<Part> known(Country country, int count) {
        List<Part> known = country.typical().isEmpty() ? country.parts().stream().filter(part -> !part.group().rest()).toList() : country.typical();
        return known.stream().limit(count).toList();
    }

    private Optional<IndustryDay> day(Collection<Firm> firms) {
        return prices == null ? Optional.empty() : IndustryDay.of(firms, prices);
    }

    @Override public String hint(String code) {
        Country country = world.country(code).filter(Country::known).orElse(null);
        if (country == null) return "keine Firmenliste vorhanden";
        if (choice == null) return known(country, NAMES).stream().map(part -> part.group().label()).collect(Collectors.joining(", "));
        List<Firm> firms = country.firms(choice);
        if (firms.isEmpty()) return choice.label() + ": keine der großen Firmen";
        return choice.label() + ": " + percent(country.percent(choice)) + " der großen Firmen"
                + day(firms).map(day -> ", " + WorldText.onDay(day.day(), today.get()) + " " + WorldText.rounded(day.percent())).orElse("");
    }

    @Override public boolean atlas() {
        return true;
    }

    @Override public Scale scale() {
        if (choice == null) return null;
        String strongest = world.strongest(choice).stream().findFirst().map(country -> percent(country.percent(choice))).orElse("0 %");
        return new Scale("share", choice.label() + ": Je heller ein Land, desto mehr seiner großen Firmen gehören zu dieser Branche, am hellsten "
                + strongest + ". Firmen zählen nach ihrer groben Größe, Börsenwerte stecken nicht darin. Die Zahl ist die Bewegung der Aktien "
                + "am letzten Handelstag, wo Kurse vorliegen. Dunkelgrau: keine Firmenliste vorhanden.");
    }

    static String percent(double percent) {
        return percent > 0 && percent < 1 ? "unter 1\u00a0%" : Math.round(percent) + "\u00a0%";
    }

    // ── The card of a country ───────────────────────────────────

    private static final String TRADES = "Branchen", MINE = "Deine Werte", LARGE = "Große Firmen", CHOSEN = "chosen", FEWER = "nur die größten";

    /** The industries of a country and its largest companies, the user's own first. */
    List<CountryCard.Section> sections(String code) {
        Country country = world.country(code).orElse(null);
        if (country == null) return List.of();
        List<CountryCard.Section> sections = new ArrayList<>();
        List<Company> mine = own.stream().filter(company -> company.home().equals(code)).toList();
        if (choice != null) {
            sections.add(chosen(country, mine));
            sections.add(industries(country));
            return sections;
        }
        if (country.known()) sections.add(industries(country));
        if (!mine.isEmpty()) sections.add(new CountryCard.Section(MINE, firms(MINE, mine.stream().map(this::line).toList())));
        Set<String> named = mine.stream().map(Company::isin).collect(Collectors.toSet());
        List<CountryCard.Line> others = country.firms().stream().filter(firm -> !named.contains(firm.isin())).map(this::line).toList();
        if (!others.isEmpty()) sections.add(new CountryCard.Section(LARGE, "Grundlage: " + country.basis() + ".", firms(LARGE, others)));
        return sections;
    }

    private CountryCard.Section chosen(Country country, List<Company> mine) {
        List<Firm> firms = country.firms(choice);
        String heading = choice.label() + (firms.isEmpty() ? "" : " · " + percent(country.percent(choice)) + " der großen Firmen");
        if (firms.isEmpty()) return new CountryCard.Section(heading, List.of(new CountryCard.Note("Keine der großen Firmen gehört zu dieser Branche.")));
        Set<String> owned = mine.stream().map(Company::isin).collect(Collectors.toSet());
        List<CountryCard.Line> order = firms.stream().sorted(Comparator.comparing((Firm firm) -> !owned.contains(firm.isin()))).map(this::line).toList();
        List<CountryCard.Line> lines = new ArrayList<>();
        day(firms).ifPresent(day -> lines.add(new CountryCard.Row("Im Schnitt " + WorldText.rounded(day.percent()) + " " + WorldText.onDay(day.day(), today.get()),
                day.count() == 1 ? "1 Firma mit Kurs" : day.count() + " Firmen mit Kurs")));
        lines.addAll(firms(CHOSEN, order));
        return new CountryCard.Section(heading, about(country, firms.size(), country.percent(choice), world.usual(choice)), lines);
    }

    /** The first companies of a list and a line that opens the others; of a very long list never all. */
    private List<CountryCard.Line> firms(String list, List<CountryCard.Line> all) {
        // For a single one more the line that leads to it would take the same room.
        if (all.size() <= FIRMS + 1) return all;
        boolean open = whole.contains(list);
        int shown = open ? Math.min(MOST_FIRMS, all.size()) : FIRMS;
        List<CountryCard.Line> lines = new ArrayList<>(all.subList(0, shown));
        if (open && shown < all.size()) lines.add(new CountryCard.Note("und " + (all.size() - shown) + " kleinere"));
        lines.add(new CountryCard.Row(open ? FEWER : "und " + (all.size() - shown) + " weitere", "", MORE + list));
        return lines;
    }

    private CountryCard.Section industries(Country country) {
        List<Part> parts = country.parts().stream().filter(part -> !part.group().unknown()).toList();
        double largest = parts.stream().mapToDouble(Part::percent).max().orElse(1);
        Set<String> outstanding = new HashSet<>();
        known(country, ICONS).forEach(part -> outstanding.add(part.group().code()));
        List<CountryCard.Line> lines = new ArrayList<>();
        int shown = whole.contains(TRADES) || parts.size() <= BARS + 1 ? parts.size() : BARS;
        for (Part part : parts.subList(0, shown)) {
            boolean now = choice != null && choice.label().equals(part.group().label());
            lines.add(new CountryCard.Bar(IndustryIcons.of(part.group()), part.group().label(), percent(part.percent()), part.percent() / largest,
                    choice == null ? outstanding.contains(part.group().code()) : now,
                    about(country, part.firms().size(), part.percent(), part.usual()) + (now ? " Klick zeigt wieder alle Branchen." : " Klick zeigt die Branche auf der Weltkugel."),
                    INDUSTRY + (now ? "" : part.group().code())));
        }
        double others = parts.subList(shown, parts.size()).stream().mapToDouble(Part::percent).sum();
        if (shown < parts.size()) lines.add(new CountryCard.Row("und " + (parts.size() - shown) + " weitere, zusammen " + percent(others), "", MORE + TRADES));
        else if (parts.size() > BARS + 1) lines.add(new CountryCard.Row(FEWER, "", MORE + TRADES));
        country.parts().stream().filter(part -> part.group().unknown()).findFirst().ifPresent(part ->
                lines.add(new CountryCard.Note(part.group().label() + ": " + percent(part.percent()))));
        return new CountryCard.Section(TRADES, "Welche Branchen die großen Firmen des Landes haben. Hervorgehoben ist, wofür das Land bekannt ist: "
                + "deutlich mehr als in den meisten Ländern. Grundlage: " + country.basis() + ".", lines);
    }

    private static String about(Country country, int firms, double percent, double usual) {
        return firms + " von " + country.firms().size() + " Firmen, nach grober Größe gewichtet " + percent(percent) + ". Im Durchschnitt aller Länder sind es "
                + percent(usual) + ". Grundlage: " + country.basis() + ".";
    }

    private CountryCard.Line line(Company company) {
        return world.firm(company.isin()).map(this::line).orElseGet(() ->
                line(new Firm(company.isin(), company.name(), company.home(), company.size(), "", null)));
    }

    private CountryCard.Line line(Firm firm) {
        Optional<CaseMoves.Day> day = prices == null ? Optional.empty() : prices.day(firm.isin());
        boolean found = reachable.test(firm);
        String about = firm.name() + (firm.industry().isEmpty() ? "" : ", " + firm.industry())
                + day.map(move -> ", " + WorldText.onDay(move.day(), today.get()) + " " + WorldText.percent(move.percent())).orElse("") + "."
                + (found ? " Klick öffnet den Chart." : "");
        return new CountryCard.Share(firm.name(), remarks.getOrDefault(firm, firm.industry()), day.map(move -> WorldText.rounded(move.percent())).orElse(""),
                day.map(move -> WorldText.direction(move.percent())).orElse(0), about, found ? FIRM + firm.country() + ":" + firm.name() : "");
    }

    /** The company a line of the card stands for. */
    Optional<Firm> firm(String id) {
        String[] parts = id.substring(FIRM.length()).split(":", 2);
        return world.country(parts[0]).stream().flatMap(country -> country.firms().stream()).filter(firm -> firm.name().equals(parts[1])).findFirst()
                .or(() -> own.stream().filter(company -> company.home().equals(parts[0]) && company.name().equals(parts[1])).findFirst()
                        .map(company -> new Firm(company.isin(), company.name(), company.home(), company.size(), "", null)));
    }
}
