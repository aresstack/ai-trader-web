package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.CountryIndustries;
import com.aresstack.aitrader.application.impact.IndustryChoice;
import com.aresstack.aitrader.application.impact.IndustryGroup;
import com.aresstack.aitrader.application.impact.IndustryGroups;
import com.aresstack.aitrader.application.impact.WorldImpact.Own;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.world.MarketRegion;
import com.aresstack.aitrader.domain.world.WorldCase;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.IndustryIcons;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.ui.ValueChip;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.time.Instant;
import java.time.ZoneId;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The row above the events: what they are about, where, and whom they concern. Works like the filters of the news
 * window; every choice says how many events it holds, and one that holds none is grey.
 */
final class WorldFilters extends FitRow {
    /** More countries than this make the menu longer than the screen; the others are a click on the globe away. */
    private static final int MOST_COUNTRIES = 24;
    private static final double LEAST_SEARCH = 110;
    private static final String EVENTS = "Vorgänge zeigen", GLOBE = "Weltkugel zeigen", ALONE = "Weltkugel im ganzen Fenster zeigen";
    /** Only a longer value, i.e. the long name of a company, may be cut when there is no room at all. */
    private static final int SHORT = 26;

    private final WorldCountries countries;
    private final List<String> themes;
    private final ZoneId zone;
    private final Runnable changed;
    private final ValueChip theme = new ValueChip("Worum es geht");
    private final ValueChip place = new ValueChip("Region oder Land. Ein Klick auf die Weltkugel wählt ebenfalls ein Land.");
    private final ValueChip industry = new ValueChip("Branche: Die Weltkugel zeigt, wo sie zu Hause ist, die Liste nur Vorgänge, die sie treffen.");
    private final ValueChip subject = new ValueChip("Wen die Vorgänge betreffen: alle, deine Werte oder einen einzelnen Wert");
    private final SearchField search = new SearchField("Filtern …", Icons.FILTER);
    /** The events beside the globe, or the globe alone; in a window with room for one part only one or the other. */
    private final IconButton turn = new IconButton(Icons.LIST, EVENTS);
    private final Label state = new Label();
    private final ProgressIndicator reading = new ProgressIndicator();
    private final Tooltip stateTip = new Tooltip();
    private WorldFilter filter = WorldFilter.ALL;
    private WorldSubject.Kind kind = WorldSubject.Kind.ALL;
    private Company share;
    private Company focus;
    private WorldView view = WorldView.none();
    private List<Own> own = List.of();
    /** Tells which industries of the events a choice means; null until it has been read. */
    private CountryIndustries world;
    private boolean quiet;

    /** @param changed the user has chosen something else */
    WorldFilters(WorldCountries countries, List<String> themes, ZoneId zone, Runnable changed) {
        super(Ui.GAP);
        this.countries = countries;
        this.themes = List.copyOf(themes);
        this.zone = zone;
        this.changed = changed;
        getStyleClass().add("toolbar");
        for (ValueChip chip : List.of(theme, place, industry, subject)) chip.setMenuSide(Side.BOTTOM);
        turn.setId("world-turn");
        turn.setVisible(false);
        turn.setManaged(false);
        AdvisorMay.press(turn);
        theme.setId("world-theme");
        place.setId("world-place");
        industry.setId("world-industry");
        subject.setId("world-subject");
        // By these names an advisor and a lesson set them.
        theme.setAccessibleText("Thema");
        place.setAccessibleText("Region oder Land");
        industry.setAccessibleText("Branche");
        subject.setAccessibleText("Betrifft");
        search.setId("world-search");
        search.textField().setAccessibleText("Vorgänge filtern");
        theme.setItems(this::themeItems);
        place.setItems(this::placeItems);
        industry.setItems(this::industryItems);
        subject.setItems(this::subjectItems);
        search.textProperty().addListener((observable, before, text) -> {
            filter = filter.withText(text);
            if (!quiet) changed.run();
        });
        state.getStyleClass().add("panel-status");
        state.setId("world-state");
        stateTip.setWrapText(true);
        stateTip.setMaxWidth(460);
        state.setTooltip(stateTip);
        reading.setMinSize(12, 12);
        reading.setPrefSize(12, 12);
        reading.setMaxSize(12, 12);
        reading.setVisible(false);
        reading.setManaged(false);
        Tooltip.install(reading, new Tooltip("Meldungen werden gelesen"));
        HBox status = new HBox(5, reading, state);
        status.setAlignment(Pos.CENTER_RIGHT);
        // In a narrow window the row gives up what is least used; nothing is cut off, and the text filter stays usable.
        Node statusSlot = givesWay(status, Ui.GAP);
        Node themeSlot = givesWay(theme, Ui.GAP);
        Node placeSlot = givesWay(place, Ui.GAP);
        Node industrySlot = givesWay(industry, Ui.GAP);
        search.setMinWidth(LEAST_SEARCH);
        search.setPrefWidth(LEAST_SEARCH);
        search.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(search, Priority.ALWAYS);
        getChildren().addAll(turn, themeSlot, placeSlot, industrySlot, subject, search, statusSlot);
        name();
    }

    /** @param pressed the user wants to see the other of the two */
    void onTurn(Runnable pressed) {
        turn.setOnAction(event -> pressed.run());
    }

    /**
     * @param globe  there is a globe in the window, so there is something to choose
     * @param events the events are there, so the button leads to the globe
     * @param both   there is room for both, so the button makes the globe larger instead of bringing it
     */
    void showTurn(boolean globe, boolean events, boolean both) {
        turn.setVisible(globe);
        turn.setManaged(globe);
        String icon = events ? Icons.GLOBE : Icons.LIST;
        if (!icon.equals(turn.icon())) turn.setIcon(icon);
        turn.setTooltipText(!events ? EVENTS : both ? ALONE : GLOBE);
    }

    // ── The choice ──────────────────────────────────────────────

    WorldFilter filter() {
        return filter;
    }

    WorldSubject.Kind kind() {
        return kind;
    }

    /** The share the list is about: the one chosen here, or the one in focus; null for none. */
    Company company() {
        return switch (kind) {
            case SHARE -> share;
            case FOCUS -> focus;
            default -> null;
        };
    }

    /** The share somebody asked the window for; null while it is about all events, the user's shares or the one in focus. */
    Company asked() {
        return kind == WorldSubject.Kind.SHARE ? share : null;
    }

    /** Sets what the window is about without telling it; the place and the industry stay. */
    void set(Set<String> wantedThemes, WorldSubject.Kind wantedKind, Company wantedShare) {
        Set<String> known = new LinkedHashSet<>(wantedThemes);
        known.retainAll(themes);
        filter = filter.withThemes(known);
        kind = wantedKind == WorldSubject.Kind.SHARE && wantedShare == null ? WorldSubject.Kind.ALL : wantedKind;
        share = wantedShare;
        name();
    }

    /** Narrows to a country or a part of the world; null for the whole world. */
    void place(WorldCountries.Place wanted) {
        filter = wanted == null || wanted.everywhere() ? filter.withPlace("", Set.of()) : filter.withPlace(wanted.label(), wanted.codes());
        name();
    }

    /** Narrows to one industry; null for all of them. */
    void industry(IndustryChoice choice) {
        filter = filter.withIndustry(trade(choice));
        name();
    }

    private WorldFilter.Trade trade(IndustryChoice choice) {
        return choice == null ? null : new WorldFilter.Trade(choice, world == null ? null : world.chain(choice));
    }

    /** From now on it is known which events an industry means, also the one that is chosen already. */
    void know(CountryIndustries industries) {
        world = industries;
        if (filter.industry() != null) filter = filter.withIndustry(trade(filter.industry().choice()));
    }

    void about(WorldSubject.Kind wanted, Company company) {
        kind = wanted;
        if (company != null) share = company;
        name();
    }

    /** Shows everything again, for everybody. */
    void reset() {
        filter = WorldFilter.ALL;
        kind = WorldSubject.Kind.ALL;
        quiet = true;
        search.setText("");
        quiet = false;
        name();
    }

    Company focus() {
        return focus;
    }

    /** The share in focus in the other windows; null for none. */
    void focus(Company company) {
        focus = company;
        name();
    }

    // ── What there is to choose from ────────────────────────────

    void show(WorldView shown, List<Own> shares) {
        view = shown;
        own = List.copyOf(shares);
    }

    /**
     * @param readAt when the news sources were last read; null before the first time
     * @param lines  what they delivered, one line per source
     */
    void state(boolean busy, Instant readAt, List<String> lines) {
        if (reading.isVisible() != busy) {
            reading.setVisible(busy);
            reading.setManaged(busy);
        }
        String text = readAt == null ? "" : "Stand " + CaseText.time(readAt, zone);
        if (!text.equals(state.getText())) state.setText(text);
        String tip = String.join("\n", lines);
        if (!tip.equals(stateTip.getText())) stateTip.setText(tip);
    }

    private void name() {
        theme.setValue("Thema: " + (filter.themes().isEmpty() ? "Alle" : filter.themes().size() == 1 ? filter.themes().iterator().next()
                : filter.themes().size() + " gewählt"));
        place.setValue("Region: " + (filter.place().isEmpty() ? "Alle" : filter.place()));
        industry.setValue("Branche: " + (filter.industry() == null ? "Alle" : filter.industry().choice().label()));
        Company company = company();
        subject.setValue("Betrifft: " + switch (kind) {
            case ALL -> "Alle";
            case OWN -> "Deine Werte";
            case FOCUS -> company == null ? "Wert im Fokus" : company.name() + " (im Fokus)";
            case SHARE -> company == null ? "Alle" : company.name();
        });
        subject.setMinWidth(subject.getText().length() <= SHORT ? USE_PREF_SIZE : 150);
    }

    private void choose(Runnable change) {
        change.run();
        name();
        changed.run();
    }

    private long count(Predicate<WorldView.Entry> wanted) {
        return view.entries().stream().filter(entry -> entry.worldCase().state(view.moment()) != WorldCase.State.QUIET).filter(wanted).count();
    }

    private List<MenuItem> themeItems() {
        List<MenuItem> items = new ArrayList<>();
        MenuItem all = new MenuItem("Alle");
        all.setDisable(filter.themes().isEmpty());
        all.setOnAction(event -> choose(() -> filter = filter.withThemes(Set.of())));
        items.add(all);
        items.add(new SeparatorMenuItem());
        for (String name : themes) {
            long count = count(entry -> entry.worldCase().theme().equals(name));
            CheckMenuItem item = new CheckMenuItem(name + " (" + count + ")");
            boolean chosen = filter.themes().contains(name);
            item.setSelected(chosen);
            item.setDisable(count == 0 && !chosen);
            item.setOnAction(event -> choose(() -> {
                Set<String> next = new LinkedHashSet<>(filter.themes());
                if (!next.remove(name)) next.add(name);
                filter = filter.withThemes(next);
            }));
            items.add(item);
        }
        return items;
    }

    private List<MenuItem> placeItems() {
        List<MenuItem> items = new ArrayList<>();
        items.add(place("Alle", "", Set.of(), false));
        items.add(new SeparatorMenuItem());
        for (MarketRegion region : MarketRegion.values()) {
            Set<String> codes = countries.place(region.name()).codes();
            long count = count(entry -> entry.concerns(codes));
            items.add(place(region.label() + " (" + count + ")", region.label(), codes, count == 0));
        }
        items.add(new SeparatorMenuItem());
        Map<String, Integer> events = view.byCountry();
        // What concerns the euro area as a whole stands under its name and not once for each of its members.
        Predicate<String> along = MapLayer.only(events);
        List<Country> named = new ArrayList<>();
        Set<String> euro = Set.copyOf(HeadlinePlaces.euroMembers());
        if (euro.stream().anyMatch(along)) named.add(new Country(countries.name(HeadlinePlaces.EURO_AREA), euro, count(entry -> entry.concerns(euro))));
        events.forEach((code, count) -> {
            if (countries.country(code).isPresent() && !along.test(code)) named.add(new Country(countries.name(code), Set.of(code), count));
        });
        List<Country> shown = new ArrayList<>(named.stream().sorted(Comparator.comparing(Country::events).reversed().thenComparing(Country::name))
                .limit(MOST_COUNTRIES).toList());
        // Whatever is chosen stands there as well, e.g. a country without an event that was clicked on the globe.
        if (!filter.place().isEmpty() && shown.stream().noneMatch(country -> country.name().equals(filter.place()))
                && Arrays.stream(MarketRegion.values()).noneMatch(region -> region.label().equals(filter.place()))) {
            shown.add(0, new Country(filter.place(), filter.codes(), count(entry -> entry.concerns(filter.codes()))));
        }
        for (Country country : shown) items.add(place(country.name() + " (" + country.events() + ")", country.name(), country.codes(), false));
        return items;
    }

    /** A line of the menu below the regions. */
    private record Country(String name, Set<String> codes, long events) {
    }

    private MenuItem place(String text, String name, Set<String> codes, boolean none) {
        RadioMenuItem item = new RadioMenuItem(text);
        boolean chosen = filter.place().equals(name);
        item.setSelected(chosen);
        item.setDisable(none && !chosen);
        item.setOnAction(event -> choose(() -> filter = filter.withPlace(name, codes)));
        return item;
    }

    /** The industries in everyday words, each with the sign it has on the globe. One without a running event still has its countries. */
    private List<MenuItem> industryItems() {
        List<MenuItem> items = new ArrayList<>();
        IndustryChoice chosen = filter.industry() == null ? null : filter.industry().choice();
        MenuItem all = industry("Alle", null, chosen == null);
        items.add(all);
        items.add(new SeparatorMenuItem());
        List<IndustryGroup> groups = IndustryGroups.bundled().all().stream().filter(group -> !group.rest())
                .sorted(Comparator.comparing(IndustryGroup::label, Collator.getInstance(Locale.GERMAN))).toList();
        // An advisor or another window may have asked for something finer or wider than what stands here.
        if (chosen != null && groups.stream().noneMatch(group -> group.label().equals(chosen.label()))) {
            items.add(industry(chosen.label(), chosen, true));
            items.add(new SeparatorMenuItem());
        }
        for (IndustryGroup group : groups) {
            IndustryChoice choice = IndustryChoice.of(group);
            WorldFilter wanted = WorldFilter.ALL.withIndustry(trade(choice));
            long count = world == null ? 0 : count(wanted::takes);
            MenuItem item = industry(count == 0 ? group.label() : group.label() + " (" + count + ")", choice, chosen != null && chosen.label().equals(group.label()));
            item.setGraphic(Icons.of(IndustryIcons.of(group), 14));
            items.add(item);
        }
        return items;
    }

    private MenuItem industry(String text, IndustryChoice choice, boolean chosen) {
        RadioMenuItem item = new RadioMenuItem(text);
        item.setMnemonicParsing(false);
        item.setSelected(chosen);
        item.setOnAction(event -> choose(() -> industry(choice)));
        return item;
    }

    private List<MenuItem> subjectItems() {
        List<MenuItem> items = new ArrayList<>();
        items.add(subject("Alle Vorgänge (" + count(entry -> true) + ")", WorldSubject.Kind.ALL, null, false));
        items.add(own.isEmpty() ? subject("Deine Werte (Watchlist und Depot sind leer)", WorldSubject.Kind.OWN, null, true)
                : subject("Deine Werte (" + count(entry -> !entry.own().isEmpty()) + ")", WorldSubject.Kind.OWN, null, false));
        items.add(focus == null ? subject("Wert im Fokus (keine Aktie gewählt)", WorldSubject.Kind.FOCUS, null, true)
                : subject("Wert im Fokus: " + focus.name(), WorldSubject.Kind.FOCUS, null, false));
        if (share != null && own.stream().noneMatch(mine -> mine.company().isin().equals(share.isin()))) {
            items.add(subject(share.name(), WorldSubject.Kind.SHARE, share, false));
        }
        if (own.isEmpty()) return items;
        Map<String, Integer> events = new HashMap<>();
        for (WorldView.Entry entry : view.entries()) {
            if (entry.worldCase().state(view.moment()) == WorldCase.State.QUIET) continue;
            entry.own().forEach(step -> events.merge(step.company().isin(), 1, Integer::sum));
        }
        Menu mine = new Menu("Einer deiner Werte");
        own.stream().map(Own::company).sorted(Comparator.comparing((Company company) -> events.getOrDefault(company.isin(), 0)).reversed()
                .thenComparing(Company::name)).forEach(company -> mine.getItems().add(subject(company.name() + " (" + events.getOrDefault(company.isin(), 0) + ")",
                WorldSubject.Kind.SHARE, company, false)));
        items.add(new SeparatorMenuItem());
        items.add(mine);
        return items;
    }

    private MenuItem subject(String text, WorldSubject.Kind wanted, Company company, boolean none) {
        RadioMenuItem item = new RadioMenuItem(text);
        item.setMnemonicParsing(false);
        boolean chosen = kind == wanted && (company == null || share != null && company.isin().equals(share.isin()));
        item.setSelected(chosen);
        item.setDisable(none && !chosen);
        item.setOnAction(event -> choose(() -> {
            kind = wanted;
            if (company != null) share = company;
        }));
        return item;
    }

    // ── For tests ───────────────────────────────────────────────

    ValueChip themeChip() {
        return theme;
    }

    ValueChip placeChip() {
        return place;
    }

    ValueChip industryChip() {
        return industry;
    }

    ValueChip subjectChip() {
        return subject;
    }

    SearchField search() {
        return search;
    }

    String stateText() {
        return state.getText();
    }

    static Collection<String> texts(ValueChip chip) {
        return chip.items().stream().filter(item -> item.getText() != null).map(MenuItem::getText).toList();
    }
}
