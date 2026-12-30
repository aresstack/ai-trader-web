package demo.ui.fx.settings;

import com.aresstack.aitrader.application.search.ProgramEntry;
import com.aresstack.aitrader.application.search.ProgramSearch;
import demo.ui.fx.present.GuidedWindow;
import demo.ui.fx.present.Setting;
import demo.ui.fx.ui.SearchableChoice;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.Pane;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The settings as an advisor explains them: what can be set, where that stands, and a frame around it. The user alone
 * enters and saves something here.
 *
 * <p>What is told are names, explanations and, on the pages that allow it ({@link SettingsPage#told}), what a switch, a
 * choice or a number stands on. What is typed into a field is never told: it may be a key, a login or a folder.
 */
public final class SettingsGuide implements GuidedWindow {
    static final String NAME = "einstellungen";
    private static final String TITLE = "Einstellungen";
    /** Between the parts of a way, e.g. "Meldungen > Alarme > Ton". */
    private static final String STEP = " > ";
    /** So many settings are listed with their explanations; more only by name. */
    private static final int EXPLAINED = 14;
    /** So many hits of a search are told. */
    private static final int HITS = 10;
    /** So many choices of a drop-down are named. */
    private static final int CHOICES = 14;
    /** What says more than this about itself, such as a table, says it on its page and not in the overview. */
    private static final int BRIEF = 120;

    private final SettingsWindow window;
    private final Supplier<Window> owner;

    /** @param owner the window the settings stand beside */
    public SettingsGuide(SettingsWindow window, Supplier<Window> owner) {
        this.window = Objects.requireNonNull(window, "window");
        this.owner = Objects.requireNonNull(owner, "owner");
    }

    /**
     * Something in the settings: a page, one of its sheets, a card or one thing set on it. What it is not made of is null.
     */
    private record Place(SettingsPage page, SettingsSheet sheet, SettingsSection card, SettingsSection.Entry entry) {
        String name() {
            return entry != null ? entry.name() : card != null ? card.title() : sheet != null ? sheet.title() : page.title();
        }

        String help() {
            if (entry != null) return entry.help();
            if (card != null) return card.help();
            return sheet != null ? "" : topic(page).map(SettingsTopic::details).orElse("");
        }

        /** The names one goes by to get there, the page first; a sheet only where there are several. */
        List<String> way() {
            List<String> way = new ArrayList<>(List.of(page.title()));
            if (sheet != null && page.sheets().size() > 1) way.add(sheet.title());
            if (card != null) way.add(card.title());
            if (entry != null) way.add(entry.name());
            return way;
        }

        String path() {
            return String.join(STEP, way());
        }

        /** Whether this lies on the page, the sheet or the card given. */
        boolean within(Place other) {
            return page == other.page && (other.sheet == null || sheet == other.sheet) && (other.card == null || card == other.card);
        }

        /** What is meant first when several are called the same: what is set, then the page one knows from its tab. */
        int rank() {
            return entry != null ? 0 : card != null ? 3 : sheet != null ? 2 : 1;
        }
    }

    @Override public String name() {
        return NAME;
    }

    @Override public String title() {
        return TITLE;
    }

    // ── Reading ───────────────────────────────────────────────

    @Override public String read(String containing) {
        String wanted = containing == null ? "" : containing.strip();
        return over(pages -> {
            List<Place> places = places(pages);
            if (wanted.isEmpty()) return overview(places);
            List<Place> named = named(places, wanted);
            if (named.isEmpty()) named = found(places, wanted).stream().limit(HITS).toList();
            if (named.isEmpty()) return "In den Einstellungen passt nichts zu „" + wanted + "“. Die Seiten sind: "
                    + String.join(", ", pages.stream().map(SettingsPage::title).toList()) + ".";
            StringBuilder text = new StringBuilder(head());
            for (Place place : named) {
                // What is told with the card or the page around it is not told twice.
                if (named.stream().anyMatch(other -> other != place && other.entry() == null && place.within(other) && other.rank() != place.rank())) continue;
                if (place.entry() != null) setting(text, place, true, "");
                else holding(text, place, places);
            }
            return text.toString().stripTrailing();
        });
    }

    private String head() {
        return "Einstellungen, " + (showing() ? "gerade offen" : "gerade zu") + ". Der Nutzer öffnet sie über das Menü ☰ › Einstellungen. Eingeben und "
                + "speichern kann nur er selbst; view_point zeigt ihm die Stelle. Was er in Felder getippt hat, steht hier nicht.\n";
    }

    private static String overview(List<Place> places) {
        StringBuilder text = new StringBuilder("Die Einstellungen, geöffnet über das Menü ☰ › Einstellungen. Eingeben und speichern kann nur der Nutzer "
                + "selbst; view_point zeigt ihm die Stelle, z. B. target Meldungen > Ton. Mit containing kommen die Erklärungen und die Auswahl dazu, "
                + "für eine Seite oder für ein Wort wie Finnhub. Was er in Felder getippt hat, steht hier nicht.\n");
        for (Place card : places) {
            if (card.page() != null && card.sheet() == null) {
                text.append(card.name()).append('\n');
                continue;
            }
            if (card.card() == null || card.entry() != null) continue;
            List<Place> inside = places.stream().filter(place -> place.entry() != null && place.within(card)).toList();
            List<String> way = card.way();
            text.append("  ").append(String.join(STEP, way.subList(1, way.size()))).append(": ");
            if (inside.isEmpty()) text.append("eine Liste\n");
            else if (card.page().longList() && inside.size() > 3) {
                text.append(inside.size()).append(" Einstellungen, z. B. ").append(inside.get(0).name()).append('\n');
            } else {
                text.append(String.join(" · ", inside.stream().map(place -> place.name() + (now(place).length() > BRIEF ? "" : standing(place))).toList()))
                        .append('\n');
            }
        }
        return text.append("Unten: ").append(SettingsWindow.SAVE).append(" · ").append(SettingsWindow.CANCEL).toString();
    }

    /** A page, a sheet or a card with everything on it. */
    private static void holding(StringBuilder text, Place place, List<Place> places) {
        text.append(place.path());
        if (!place.help().isBlank()) text.append(": ").append(line(place.help()));
        text.append('\n');
        List<Place> inside = places.stream().filter(other -> other.entry() != null && other.within(place)).toList();
        for (Place setting : inside) setting(text, setting, inside.size() <= EXPLAINED, "  ");
        if (inside.size() > EXPLAINED) text.append("  Die Erklärung zu einer Einstellung kommt mit ihrem Namen in containing.\n");
    }

    private static void setting(StringBuilder text, Place place, boolean explained, String indent) {
        text.append(indent).append(place.path()).append(standing(place)).append('\n');
        if (!explained) return;
        List<String> choices = place.page().told() ? choices(place.entry()) : List.of();
        if (!choices.isEmpty()) {
            text.append(indent).append("  Zur Wahl: ").append(String.join(", ", choices.subList(0, Math.min(CHOICES, choices.size()))));
            if (choices.size() > CHOICES) text.append(" und ").append(choices.size() - CHOICES).append(" weitere");
            text.append('\n');
        }
        if (!place.help().isBlank()) text.append(indent).append("  ").append(line(place.help())).append('\n');
    }

    private static String line(String text) {
        return text.strip().replaceAll("\\s*\\n\\s*", " ");
    }

    // ── What a setting stands on ──────────────────────────────

    /** " = Glocke", or nothing where that is not told. */
    private static String standing(Place place) {
        String now = now(place);
        boolean grey = place.entry().controls().stream().findFirst().filter(Node::isDisabled).isPresent();
        return (now.isEmpty() ? "" : " = " + now) + (grey ? " (gerade nicht wählbar)" : "");
    }

    private static String now(Place place) {
        if (!place.entry().state().isEmpty()) return place.entry().state();
        if (!place.page().told()) return "";
        StringBuilder now = new StringBuilder();
        List<Node> controls = place.entry().controls();
        for (Node control : controls) {
            // What belongs to a switch that is off says nothing.
            if (control.isDisabled() && control != controls.getFirst()) continue;
            String said = said(control);
            if (said.isBlank()) continue;
            boolean after = !now.isEmpty() && control != controls.getFirst();
            now.append(!after ? "" : now.length() < 4 && Setting.readable(controls.getFirst()).filter(first -> first.kind().equals("switch")).isPresent()
                    ? ", " : " ").append(said.strip());
        }
        // Nothing but a unit is no value.
        return controls.stream().allMatch(control -> control instanceof Label) ? "" : now.toString();
    }

    private static String said(Node control) {
        if (!control.isVisible() || control instanceof PasswordField) return "";
        // One nobody can type into only shows what was pressed, e.g. a key.
        if (control instanceof TextInputControl field) return field.isEditable() || field.getText() == null ? "" : field.getText();
        // It takes any name typed by hand as well; only one the program offers is told.
        if (control instanceof SearchableChoice choice) return choice.getItems().contains(choice.getText()) ? choice.getText() : "";
        if (control instanceof Label text) return text.getText();
        Optional<Setting> setting = Setting.readable(control);
        if (setting.isPresent()) return setting.get().value();
        if (!(control instanceof Pane pane)) return "";
        return String.join(" ", pane.getChildren().stream().map(SettingsGuide::said).filter(said -> !said.isBlank()).toList());
    }

    /** What can be chosen, where the setting is one drop-down. */
    private static List<String> choices(SettingsSection.Entry entry) {
        return entry.controls().stream().map(Setting::readable).flatMap(Optional::stream).filter(setting -> setting.kind().equals("choice"))
                .findFirst().map(Setting::options).orElse(List.of());
    }

    @Override public Optional<String> value(String target) {
        try {
            return over(pages -> Optional.of(find(pages, target)).filter(place -> place.entry() != null).map(SettingsGuide::now).filter(now -> !now.isEmpty()));
        } catch (IllegalArgumentException unknown) {
            return Optional.empty();
        }
    }

    // ── Finding ───────────────────────────────────────────────

    @Override public void check(String target, String value) {
        if (button(target).isPresent()) return;
        over(pages -> {
            Place place = find(pages, target);
            List<String> choices = value == null || place.entry() == null || !place.page().told() ? List.of() : choices(place.entry());
            // Beside the choice there may be a switch in the same line.
            if (!choices.isEmpty() && place.entry().controls().size() == 1 && choices.stream().noneMatch(choice -> choice.equalsIgnoreCase(value.strip()))) {
                throw new IllegalArgumentException("„" + place.name() + "“ kennt „" + value.strip() + "“ nicht. Zur Wahl: " + String.join(", ", choices) + ".");
            }
            return place;
        });
    }

    /** The name of the button below the pages that is meant. */
    private static Optional<String> button(String target) {
        return List.of(SettingsWindow.SAVE, SettingsWindow.CANCEL).stream().filter(name -> name.equalsIgnoreCase(target.strip())).findFirst();
    }

    private static Place find(List<SettingsPage> pages, String target) {
        List<Place> places = places(pages);
        List<Place> named = named(places, target);
        if (!named.isEmpty()) return named.getFirst();
        List<Place> found = found(places, target);
        if (!found.isEmpty()) return found.getFirst();
        throw new IllegalArgumentException("In den Einstellungen finde ich „" + target.strip() + "“ nicht. view_read mit panel einstellungen nennt, was es gibt; "
                + "containing sucht nach Wörtern.");
    }

    /**
     * What is called exactly so, or lies at the end of the way given, e.g. "Meldungen > Ton"; what is meant first comes
     * first. A way that begins with the settings themselves is the whole one: "Einstellungen > Ton" is the page.
     */
    private static List<Place> named(List<Place> places, String target) {
        List<String> way = new ArrayList<>(List.of(target.strip().split("\\s*[>›/]\\s*")));
        if (way.size() > 1 && way.getFirst().equalsIgnoreCase(TITLE)) {
            way.removeFirst();
            List<Place> whole = places.stream().filter(place -> place.path().equalsIgnoreCase(String.join(STEP, way))).toList();
            if (!whole.isEmpty()) return whole;
        }
        return places.stream().filter(place -> place.name().equalsIgnoreCase(way.getLast()) && leads(way, place.way()))
                .sorted(Comparator.comparingInt(Place::rank)).toList();
    }

    /** Whether the names given lie on the way in their order. */
    private static boolean leads(List<String> given, List<String> way) {
        int at = 0;
        for (String name : way) if (at < given.size() && name.equalsIgnoreCase(given.get(at))) at++;
        return at == given.size();
    }

    /** What the words fit, the best first. */
    private static List<Place> found(List<Place> places, String words) {
        Map<ProgramEntry, Place> entries = new IdentityHashMap<>();
        List<ProgramEntry> offered = new ArrayList<>();
        for (Place place : places) {
            List<String> way = place.way();
            List<String> around = new ArrayList<>(way.subList(0, way.size() - 1));
            if (place.sheet() == null) topic(place.page()).ifPresent(topic -> around.addAll(topic.words()));
            ProgramEntry entry = new ProgramEntry(TITLE, place.name(), place.help(), around, () -> { });
            entries.put(entry, place);
            offered.add(entry);
        }
        ProgramSearch search = new ProgramSearch();
        search.register(NAME, 0, () -> offered);
        return search.find(words.replaceAll("[>›/]", " ")).stream().map(hit -> entries.get(hit.entry())).toList();
    }

    private static Optional<SettingsTopic> topic(SettingsPage page) {
        return SettingsTopic.ALL.stream().filter(topic -> topic.page().equals(page.id())).findFirst();
    }

    /** Every page with its sheets, cards and settings, in the order of the window. */
    private static List<Place> places(List<SettingsPage> pages) {
        List<Place> places = new ArrayList<>();
        for (SettingsPage page : pages) {
            places.add(new Place(page, null, null, null));
            for (SettingsSheet sheet : page.sheets()) {
                if (page.sheets().size() > 1) places.add(new Place(page, sheet, null, null));
                for (SettingsSection card : sheet.sections()) {
                    places.add(new Place(page, sheet, card, null));
                    for (SettingsSection.Entry entry : card.entries()) places.add(new Place(page, sheet, card, entry));
                }
            }
        }
        return places;
    }

    /** Looks at the pages of the open window, else at new ones with the values that hold now. */
    private <T> T over(Function<List<SettingsPage>, T> looking) {
        Optional<SettingsWindow.View> open = window.open();
        if (open.isPresent()) return looking.apply(open.get().pages);
        List<SettingsPage> pages = window.pages();
        try {
            return looking.apply(pages);
        } finally {
            pages.forEach(SettingsPage::closed);
        }
    }

    // ── The window ────────────────────────────────────────────

    @Override public void open(String target, Bounds talk) {
        String page = target.isBlank() || button(target).isPresent() ? null : over(pages -> find(pages, target)).page().id();
        window.beside(owner.get(), page, talk);
    }

    @Override public Spot spot(String target) {
        SettingsWindow.View view = window.open().orElseThrow(() -> new IllegalArgumentException("Die Einstellungen sind inzwischen zu."));
        Optional<String> button = button(target);
        if (button.isPresent()) {
            return new Spot(view.button(button.get()), "Hervorgehoben: der Knopf „" + button.get() + "“ der Einstellungen. Drücken muss ihn der Nutzer selbst.");
        }
        Place place = find(view.pages, target);
        StringBuilder said = new StringBuilder("Hervorgehoben: ").append(TITLE).append(STEP).append(place.path());
        if (place.entry() != null) said.append(standing(place));
        said.append('.');
        if (!place.help().isBlank()) said.append(" Das Programm erklärt dazu: ").append(line(place.help()));
        List<String> others = named(places(view.pages), target).stream().map(Place::path).filter(path -> !path.equals(place.path())).toList();
        if (!others.isEmpty()) said.append(" So heißt auch: ").append(String.join(", ", others)).append('.');
        return new Spot(view.bring(place.page(), place.sheet(), place.entry() != null ? place.entry().node() : place.card() != null ? place.card().card() : null),
                said.toString());
    }

    @Override public Scene scene() {
        return window.open().map(view -> view.pane.getScene()).orElse(null);
    }

    @Override public boolean close() {
        return window.open().map(SettingsWindow.View::leave).orElse(true);
    }

    @Override public void leave() {
        window.open().filter(SettingsWindow.View::untouched).ifPresent(SettingsWindow.View::leave);
    }
}
