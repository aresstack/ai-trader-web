package demo.ui.fx.chart;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.chart.ShortName;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.workspace.PanelSettings.ComparisonSpec;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.timeframe.TimeframePreferencesDialog;
import demo.ui.fx.ui.IconButton;
import javafx.scene.Node;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The securities beside one chart, from the button to the line: what is compared, the list it is chosen from,
 * the coloured boxes that show it and the prices behind it. The chart view only tells which candles it asks for
 * and keeps the choice with its other settings.
 */
public final class ComparisonControl implements AutoCloseable {
    /** Two courses that part. */
    public static final String ICON = "M4 16 L9 11 L13 13 L20 5 M4 16 L9 18 L14 15 L20 17";
    /** Colours to choose from besides the chart's own; none of them is the green and red of rising and falling prices. */
    private static final List<String> SWATCHES = List.of("#F5B700", "#26C6DA", "#9B6BFF", "#4A90E2", "#FF8A3D", "#E040FB", "#8D6E63", "#B0BEC5");
    private static final Preferences PREFERENCES = Preferences.userNodeForPackage(ComparisonControl.class);
    private static final String RECENT_KEY = "chart.recentComparisons";
    private static final int RECENT = 6;
    static final String FULL = "Höchstens drei Vergleiche; erst einen anderen abwählen.";

    /** What a box shows; boxes are only built anew when this changes, not with every price. */
    private record Shown(ComparisonSpec spec, ComparisonFeed.Standing standing, boolean dark) {
    }

    private final CandleChart chart;
    private final ZoneId zone;
    private final IconButton button = new IconButton(ICON, "Vergleich mit Index, Branche oder Aktie, in Prozent");
    private final ComparisonPopup popup = new ComparisonPopup(this);
    private final List<ComparisonSpec> specs = new ArrayList<>();
    private MarketOverview overview;
    private ComparisonSource source;
    private ComparisonFeed feed;
    private Instrument instrument;
    private Listing listing;
    private Runnable onChosen = () -> { };
    private Runnable onBoxes = () -> { };
    private List<Shown> shown = List.of();

    public ComparisonControl(CandleChart chart, ZoneId zone) {
        this.chart = chart;
        this.zone = zone;
        button.setId("chart-compare");
        button.setOnAction(event -> popup.show(button));
        offer(false);
    }

    /** The button that opens the list; gone while there is nothing to compare with. */
    public IconButton button() {
        return button;
    }

    /** Where the compared securities come from; null takes the comparison out of the chart. */
    public void setSource(MarketOverview prices, ComparisonSource next) {
        if (feed != null) feed.close();
        overview = prices;
        source = next;
        feed = next == null ? null : new ComparisonFeed(overview, next, zone, this::changed);
        offer(next != null);
        if (feed != null) feed.show(List.copyOf(specs));
        changed(false);
    }

    private void offer(boolean on) {
        button.setVisible(on);
        button.setManaged(on);
    }

    /** Called when the user compares with something else, to keep the choice. */
    public void setOnChosen(Runnable handler) {
        onChosen = handler == null ? () -> { } : handler;
    }

    /** Called when {@link #boxes()} would look different. */
    public void setOnBoxes(Runnable handler) {
        onBoxes = handler == null ? () -> { } : handler;
    }

    // ── What the chart does ────────────────────────────────────

    /** @param anew whether the picture starts anew, see {@link ComparisonFeed#ask} */
    public void asked(Instrument charted, Listing venue, HistoryRequest request, boolean anew) {
        instrument = charted;
        listing = venue;
        if (feed != null && charted != null && venue != null) feed.ask(charted, venue, request, anew);
    }

    public void cleared() {
        instrument = null;
        listing = null;
        if (feed != null) feed.clear();
    }

    /** The candles on screen; a whole day is measured from the close before the first of them. */
    public void candles(List<Candle> candles, VenueHours hours) {
        if (feed != null && !candles.isEmpty()) feed.firstDay(hours.dateOf(candles.getFirst().time()));
    }

    public void disconnected() {
        if (feed != null) feed.disconnected();
    }

    /** Other colours belong to the other theme. */
    public void themeChanged() {
        showBoxes();
    }

    // ── The choice ─────────────────────────────────────────────

    public List<ComparisonSpec> specs() {
        return List.copyOf(specs);
    }

    /** Take over a choice that is already kept elsewhere, e.g. with the window. */
    public void show(List<ComparisonSpec> next) {
        if (next.equals(specs)) return;
        take(next, false);
    }

    /** Compare with something, as a click in the list does; nothing happens while there are three already. */
    public void add(String subject, String label) {
        if (chosen(subject) || full()) return;
        choose(Stream.concat(specs.stream(), Stream.of(new ComparisonSpec(subject, label,
                ComparisonColours.free(specs.stream().map(ComparisonSpec::colour).toList()), false))).toList(), false);
    }

    /** Several go at once: whoever keeps the choice answers each change, and must not bring one of them back. */
    public void remove(String... subjects) {
        List<String> gone = List.of(subjects);
        choose(specs.stream().filter(spec -> !gone.contains(spec.subject())).toList(), false);
    }

    public void setHidden(String subject, boolean hidden) {
        change(subject, spec -> spec.withHidden(hidden), !hidden);
    }

    /** @param colour a hex colour; empty takes the chart's own again */
    public void setColour(String subject, String colour) {
        String own = ComparisonColours.free(specs.stream().filter(spec -> !spec.subject().equals(subject)).map(ComparisonSpec::colour).toList());
        change(subject, spec -> spec.withColour(colour.isEmpty() ? own : colour), false);
    }

    private void change(String subject, java.util.function.UnaryOperator<ComparisonSpec> change, boolean fit) {
        choose(specs.stream().map(spec -> spec.subject().equals(subject) ? change.apply(spec) : spec).toList(), fit);
    }

    private void choose(List<ComparisonSpec> next, boolean fit) {
        if (next.equals(specs)) return;
        take(next, fit);
        onChosen.run();
    }

    private void take(List<ComparisonSpec> next, boolean fit) {
        specs.clear();
        specs.addAll(next.subList(0, Math.min(next.size(), ComparisonSpec.MOST)));
        if (feed != null) feed.show(List.copyOf(specs));
        changed(fit);
        popup.refresh();
    }

    public boolean chosen(String subject) {
        return specs.stream().anyMatch(spec -> spec.subject().equals(subject));
    }

    public boolean full() {
        return specs.size() >= ComparisonSpec.MOST;
    }

    /** A click in the list. */
    void toggle(ComparisonSource.Offer offer) {
        if (chosen(offer.subject())) {
            remove(offer.subject());
        } else if (offer.available() && !full()) {
            remember(offer);
            add(offer.subject(), offer.label());
        }
    }

    /** Where the securities to compare with come from; null while there is nothing to compare with. */
    public ComparisonSource source() {
        return source;
    }

    /** The charted security; null while there is none. */
    public Instrument instrument() {
        return instrument;
    }

    public Listing listing() {
        return listing;
    }

    // ── Chosen before ──────────────────────────────────────────

    /** Securities chosen in any chart, the latest first; what follows the charted security is not among them. */
    static List<ComparisonSource.Offer> recent() {
        List<ComparisonSource.Offer> offers = new ArrayList<>();
        for (String line : PREFERENCES.get(RECENT_KEY, "").split("\n")) {
            String[] parts = line.split("\t", -1);
            if (parts.length >= 4 && !parts[0].isBlank()) offers.add(new ComparisonSource.Offer(parts[0], parts[1], parts[2], parts[3], ""));
        }
        return offers;
    }

    /** Forget them; for tests. */
    static void forgetRecent() {
        PREFERENCES.remove(RECENT_KEY);
    }

    private static void remember(ComparisonSource.Offer offer) {
        if (ComparisonSource.relative(offer.subject())) return;
        PREFERENCES.put(RECENT_KEY, Stream.concat(Stream.of(offer), recent().stream().filter(known -> !known.subject().equals(offer.subject())))
                .limit(RECENT).map(known -> Stream.of(known.subject(), known.title(), known.label(), known.detail())
                        .map(part -> part.replace('\t', ' ').replace('\n', ' ')).collect(Collectors.joining("\t"))).collect(Collectors.joining("\n")));
    }

    // ── Picture ────────────────────────────────────────────────

    private void changed(boolean fit) {
        ComparisonLayer.Group group = feed == null ? ComparisonLayer.Group.NONE : feed.group(ownName());
        if (!group.lines().isEmpty() || !chart.comparisons().lines().isEmpty()) chart.setComparisons(group, fit);
        showBoxes();
    }

    /** The charted security as the legend calls it, by the name people know it by. */
    private String ownName() {
        return instrument == null ? "" : ShortName.of(overview.commonName(instrument));
    }

    private void showBoxes() {
        List<Shown> next = specs.stream().map(spec -> new Shown(spec, standing(spec), chart.dark())).toList();
        if (next.equals(shown)) return;
        shown = next;
        onBoxes.run();
    }

    private ComparisonFeed.Standing standing(ComparisonSpec spec) {
        return feed == null ? ComparisonFeed.Standing.WAITING : feed.standing(spec.subject());
    }

    /**
     * One box per comparison, filled with the colour of its line, beside the boxes of the indicators and used the
     * same way: a click hides or shows the line, a right click offers colour and removal.
     */
    public List<Node> boxes() {
        return feed == null ? List.of() : specs.stream().map(this::box).toList();
    }

    private Node box(ComparisonSpec spec) {
        ComparisonFeed.Standing standing = standing(spec);
        Color colour = ComparisonColours.of(spec.colour(), chart.dark());
        String hex = TimeframePreferencesDialog.hex(colour);
        ToggleButton box = new ToggleButton(label(spec));
        box.setId("chart-comparison-" + id(spec.subject()));
        box.getStyleClass().addAll("indicator-box", "comparison-box");
        String ink = spec.hidden() ? hex : TimeframePreferencesDialog.hex(ComparisonColours.ink(colour));
        // As a style, because the theme colours the text of a switch that is on.
        box.setStyle("-fx-background-color: " + (spec.hidden() ? "transparent" : hex) + "; -fx-border-color: " + hex + "; -fx-text-fill: " + ink + ";");
        box.setSelected(!spec.hidden());
        box.setFocusTraversable(false);
        box.setMinWidth(Region.USE_PREF_SIZE);
        if (!spec.hidden() && standing.phase() == ComparisonFeed.Phase.LOADING) {
            ProgressIndicator loading = new ProgressIndicator();
            loading.setPrefSize(12, 12);
            loading.setMaxSize(12, 12);
            loading.setStyle("-fx-progress-color: " + ink + ";");
            box.setGraphic(loading);
        }
        box.setOpacity(!spec.hidden() && standing.phase() == ComparisonFeed.Phase.MISSING ? 0.4 : 1);
        box.setTooltip(new Tooltip(hint(spec, standing) + "\nKlick: ein-/ausblenden · Rechtsklick: Farbe, entfernen"));
        box.setOnAction(event -> setHidden(spec.subject(), !box.isSelected()));
        ContextMenu menu = new ContextMenu();
        menu.getItems().setAll(menuItems(spec, colour));
        box.setContextMenu(menu);
        return box;
    }

    /** "index" for what follows the chart, else the ISIN: a name for tests and advisors. */
    static String id(String subject) {
        return (ComparisonSource.relative(subject) ? subject.substring(1) : subject).toLowerCase(java.util.Locale.ROOT);
    }

    /** What the chart calls it: the security it stands for now, else the name it was chosen by. */
    private String label(ComparisonSpec spec) {
        ComparisonSource.Target target = standing(spec).target();
        if (target != null) return target.label();
        return spec.label().isEmpty() ? spec.subject() : spec.label();
    }

    private String hint(ComparisonSpec spec, ComparisonFeed.Standing standing) {
        List<String> lines = new ArrayList<>();
        ComparisonSource.Target target = standing.target();
        String what = switch (spec.subject()) {
            case ComparisonSource.INDEX -> "Index zum Wert im Chart";
            case ComparisonSource.SECTOR -> "Branche zum Wert im Chart";
            case ComparisonSource.UNDERLYING -> "Basiswert des Scheins im Chart";
            default -> "";
        };
        lines.add(target == null ? label(spec) : Stream.of(target.instrument().name(), target.listing().venue()).filter(part -> !part.isBlank())
                .collect(Collectors.joining(" · ")));
        if (!what.isEmpty()) lines.add(what);
        if (spec.hidden()) lines.add("Ausgeblendet");
        else if (!standing.reason().isEmpty()) lines.add(standing.reason());
        else if (standing.phase() == ComparisonFeed.Phase.LOADING) lines.add("Kurse werden geladen.");
        else if (standing.phase() == ComparisonFeed.Phase.WAITING && instrument != null) lines.add("Wird geladen, sobald die Verbindung steht.");
        return String.join("\n", lines);
    }

    private List<MenuItem> menuItems(ComparisonSpec spec, Color now) {
        Menu colours = new Menu("Farbe");
        for (String hex : SWATCHES) {
            MenuItem item = new MenuItem(hex);
            Rectangle sample = new Rectangle(12, 12, Color.web(hex));
            sample.setArcWidth(3);
            sample.setArcHeight(3);
            item.setGraphic(sample);
            item.setOnAction(event -> setColour(spec.subject(), hex));
            colours.getItems().add(item);
        }
        ColorPicker picker = new ColorPicker(now);
        picker.setPrefWidth(120);
        picker.setOnAction(event -> setColour(spec.subject(), TimeframePreferencesDialog.hex(picker.getValue())));
        MenuItem own = new MenuItem("Standardfarbe");
        own.setDisable(ComparisonColours.own(spec.colour()));
        own.setOnAction(event -> setColour(spec.subject(), ""));
        colours.getItems().addAll(new SeparatorMenuItem(), new CustomMenuItem(picker, false), own);
        MenuItem toggle = new MenuItem(spec.hidden() ? "Einblenden" : "Ausblenden");
        toggle.setOnAction(event -> setHidden(spec.subject(), !spec.hidden()));
        MenuItem remove = new MenuItem("Entfernen");
        remove.setOnAction(event -> remove(spec.subject()));
        return List.of(colours, new SeparatorMenuItem(), toggle, remove);
    }

    // ── In words ───────────────────────────────────────────────

    /**
     * What the picture says, for whoever cannot see it: since when, and what each of them moved. Empty without
     * comparisons.
     */
    public List<String> describe() {
        List<String> lines = new ArrayList<>();
        List<ComparisonLayer.Reading> readings = chart.comparisonReadings();
        if (!readings.isEmpty()) {
            lines.add("Vergleich " + chart.comparisonSince() + ": " + readings.stream()
                    .map(reading -> (reading.label().isEmpty() ? "Wert im Chart" : reading.label()) + " " + ComparisonLayer.percent(reading.percent()))
                    .collect(Collectors.joining(", ")));
        }
        for (ComparisonSpec spec : specs) {
            ComparisonFeed.Standing standing = standing(spec);
            if (spec.hidden()) lines.add("Vergleich mit " + label(spec) + ": ausgeblendet");
            else if (standing.phase() == ComparisonFeed.Phase.MISSING) lines.add("Vergleich mit " + label(spec) + ": " + standing.reason());
            else if (standing.phase() != ComparisonFeed.Phase.SHOWN) lines.add("Vergleich mit " + label(spec) + ": wird geladen");
        }
        return lines;
    }

    /**
     * One course beside the chart as its legend has it.
     *
     * @param percent what it moved since the picture began; NaN while its line is not drawn
     * @param reason  why its line is not drawn; empty while it is there or on its way
     */
    public record Course(String subject, String label, double percent, String reason) {
        public boolean drawn() {
            return !Double.isNaN(percent);
        }
    }

    /** Everything the charted security is compared with, in the order it was chosen. */
    public List<Course> beside() {
        Map<String, Double> drawn = chart.comparisonReadings().stream().collect(Collectors.toMap(ComparisonLayer.Reading::id, ComparisonLayer.Reading::percent));
        return specs.stream().map(spec -> new Course(spec.subject(), label(spec), spec.hidden() ? Double.NaN : drawn.getOrDefault(spec.subject(), Double.NaN),
                spec.hidden() ? "ausgeblendet" : standing(spec).reason())).toList();
    }

    /** What the charted security itself moved in that time; NaN while nothing is drawn beside it. */
    public double own() {
        return chart.comparisonReadings().stream().filter(reading -> reading.id().isEmpty()).mapToDouble(ComparisonLayer.Reading::percent).findFirst().orElse(Double.NaN);
    }

    /** The list, e.g. for tests. */
    ComparisonPopup popup() {
        return popup;
    }

    @Override public void close() {
        popup.hide();
        if (feed != null) feed.close();
        feed = null;
    }
}
