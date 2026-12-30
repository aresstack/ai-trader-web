package demo.ui.fx.present;

import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.ui.PanelHeader;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TextInputControl;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.stream.Stream;

/**
 * One look at a window: what is in it, in words, and where each thing is. Made for one call of a tool and thrown
 * away with it, because the window may look different a moment later. On the JavaFX thread.
 */
final class Look {
    private static final int MOST_OPTIONS = 30;
    /** So many painted items a search lists at most. */
    private static final int MOST_FOUND = 60;
    /** So many names are offered in place of one the window does not have. */
    private static final int MOST_ALIKE = 6;
    /** So many buttons are named; a chart has dozens. */
    private static final int MOST_PRESSES = 60;
    /**
     * So long the whole text may get. The models inside the application take 12,000 characters of a result; what
     * would be cut there is better left out here with a word on how to get it.
     */
    private static final int MOST_TEXT = 11_000;
    private static final String STEP = "\\s*[>›→▸]\\s*";
    private static final String RIGHT_CLICK = "Rechtsklick";
    /** The menu in the frame of every window. */
    private static final String OPTIONS = "Optionen";
    /** What the rows a window draws as cards are called together, as a table has its name. */
    private static final String CARDS = "Karten";

    private final String label;
    private final boolean operable;
    private final PanelReader reader;
    private final Presentable presentable;
    /** The buttons of the window's own frame: its menu, minimise, close. */
    private final PanelReader frame;
    private final List<Presentable.Choice> choices = new ArrayList<>();
    /** The choices that are entries of a menu, with the menu they are in. */
    private final Map<Presentable.Choice, MenuChoice> menus = new IdentityHashMap<>();
    private final List<MenuItem> menu;

    /**
     * @param reader      the window's content and the controls in its title bar
     * @param frame       the window's own buttons, or null when it is not on screen
     * @param presentable what the window paints, or null
     * @param menu        the entries of the window's menu "Optionen"
     */
    Look(String label, boolean operable, PanelReader reader, PanelReader frame, Presentable presentable, List<MenuItem> menu) {
        this.label = label;
        this.operable = operable;
        this.reader = reader;
        this.frame = frame;
        this.presentable = presentable;
        this.menu = menu;
        if (presentable != null) choices.addAll(presentable.choices());
        add(menu, OPTIONS, "");
        // A menu in the window whose submenus are choices, e.g. "Kennzahlen" with those of the balance sheet among them.
        for (Press press : reader.presses()) if (press.opensMenu()) addInside(press.items(), press.name());
    }

    PanelReader reader() {
        return reader;
    }

    /** A choice the window does not hold itself, e.g. which perspective is open. */
    void offer(Presentable.Choice choice) {
        choices.add(0, choice);
    }

    // ── In words ───────────────────────────────────────────────

    /**
     * @param most       rows per table
     * @param from       first row to list, counted from 1
     * @param containing only rows and painted items with these words; empty for all
     */
    String describe(int most, int from, String containing) {
        StringBuilder text = new StringBuilder();
        String needle = containing.toLowerCase(Locale.ROOT).strip();
        List<Setting> settings = settings();
        if (!settings.isEmpty() || !choices.isEmpty()) {
            text.append(operable ? "Einstellungen (view_set):\n" : "Einstellungen (nur zum Lesen):\n");
            for (Presentable.Choice choice : choices) {
                text.append("  ").append(choice.name()).append(" = ").append(choice.value().isBlank() ? Setting.EMPTY : choice.value())
                        .append(options(choice.options(), menus.containsKey(choice) && menus.get(choice).several())).append('\n');
            }
            for (Setting setting : settings) {
                text.append("  ").append(setting.name()).append(" = ").append(setting.value().isBlank() ? Setting.EMPTY : shorten(setting.value(), 160));
                if (setting.kind().equals("text")) text.append(" · Textfeld");
                else if (setting.kind().equals("switch")) text.append(" · an/aus");
                else text.append(options(setting.options(), setting.several()));
                if (!setting.limits().isEmpty()) text.append(" · ").append(setting.limits());
                if (setting.disabled()) text.append(" · gerade nicht wählbar");
                text.append('\n');
            }
        }
        describePresses(text);
        for (Grid grid : reader.grids()) describe(grid, text, most, from, needle);
        List<PanelReader.Card> cards = reader.cards();
        if (!cards.isEmpty()) {
            text.append(CARDS).append(" (").append(cards.size()).append(cards.size() == 1 ? " Zeile" : " Zeilen").append(")\n");
            list(cards.size(), index -> cards.get(index).text(), text, most, from, needle);
        }
        // Headings, figures and status lines; all of them where the window has no table to read instead.
        boolean rows = reader.grids().stream().anyMatch(grid -> grid.rows() > 0);
        String words = reader.text(rows ? 900 : 4000, presentable == null ? List.of() : presentable.items().stream().map(Presentable.Item::text).toList());
        if (!words.isEmpty()) text.append("Text im Fenster (view_point zeigt auch auf ein Wort daraus): ").append(words).append('\n');
        for (TextInputControl passage : reader.passages()) {
            text.append("Zum Lesen: ").append(shorten(passage.getText().strip(), 4000)).append('\n');
        }
        // What is painted goes last: it can be long, and its rest is found by a search.
        if (presentable != null) describePainted(text, needle, containing);
        if (reader.painted() && presentable == null) {
            text.append("Das Fenster malt außerdem ein Bild. Was darin zu sehen ist, kann ich noch nicht lesen; "
                    + "desk_screenshot zeigt es dir.\n");
        }
        if (reader.loading()) text.append("Das Fenster lädt gerade noch; lies es gleich noch einmal.\n");
        if (text.isEmpty() && !reader.painted()) text.append("Dieses Fenster zeigt gerade nichts Lesbares.\n");
        return text.toString();
    }

    /** The settings of the window's controls without those a painted window names itself, e.g. the interval of a chart. */
    private List<Setting> settings() {
        return reader.settings().stream().filter(setting -> choices.stream().noneMatch(choice -> choice.name().equalsIgnoreCase(setting.name())))
                .toList();
    }

    private static String options(List<String> options, boolean several) {
        if (options.isEmpty()) return "";
        if (options.equals(List.of("an", "aus"))) return " · an/aus";
        return (several ? " · mehrere zur Wahl: " : " · zur Wahl: ")
                + String.join(", ", options.stream().limit(MOST_OPTIONS).map(option -> option.isBlank() ? Setting.EMPTY : option).toList())
                + (options.size() > MOST_OPTIONS ? ", … (" + options.size() + " insgesamt)" : "");
    }

    private void describePresses(StringBuilder text) {
        List<String> open = new ArrayList<>();
        // Several alike, e.g. the menu on every card, are named once.
        Map<String, List<Press>> alike = new LinkedHashMap<>();
        for (Press press : reader.presses()) {
            if (operable && press.allowed()) open.add(press.name() + (press.ready() ? "" : " (gerade ausgegraut)"));
            else alike.computeIfAbsent(press.named().plain() + ungreyed(press.entries()), key -> new ArrayList<>()).add(press);
        }
        if (!open.isEmpty()) text.append("Knöpfe, die du drücken darfst (view_press): ").append(String.join(" · ", open)).append('\n');
        List<String> names = alike.values().stream().map(Look::together).toList();
        if (!names.isEmpty()) {
            text.append("Knöpfe, die der Nutzer drückt (zeigen mit view_point): ")
                    .append(String.join(" · ", names.subList(0, Math.min(MOST_PRESSES, names.size()))));
            if (names.size() > MOST_PRESSES) text.append(" · … ").append(names.size() - MOST_PRESSES).append(" weitere");
            text.append('\n');
        }
        // The buttons of the frame are the same around every window, so view_list names them once for all.
        List<String> entries = Press.commands(menu).stream().filter(entry -> !entry.startsWith("Anheften")).toList();
        if (!entries.isEmpty()) text.append("Im Menü „" + OPTIONS + "“ am Fensterrahmen: ").append(String.join(", ", entries)).append('\n');
    }

    /** "Löschen (5×)", or "Karte ausblenden (Märkte), (Ideen)" where each stands in a part of the window with a heading of its own. */
    private static String together(List<Press> alike) {
        Press first = alike.get(0);
        List<String> entries = alike.size() == 1 ? first.entries() : ungreyed(first.entries());
        String behind = (entries.isEmpty() ? "" : " (Menü: " + String.join(", ", entries) + ")") + (alike.stream().anyMatch(Press::ready) ? "" : Press.GREYED);
        if (alike.size() == 1) return first.name() + behind;
        List<String> parts = alike.stream().map(press -> press.named().part()).filter(part -> !part.isEmpty()).toList();
        return first.named().plain() + " (" + (parts.size() < alike.size() ? alike.size() + "×" : String.join("), (", parts)) + ")" + behind;
    }

    private static List<String> ungreyed(List<String> entries) {
        return entries.stream().map(entry -> entry.replace(Press.GREYED, "")).toList();
    }

    private static void describe(Grid grid, StringBuilder text, int most, int from, String needle) {
        int rows = grid.rows();
        text.append(grid.name()).append(" (").append(rows).append(rows == 1 ? " Zeile" : " Zeilen").append(")");
        List<String> columns = grid.columns();
        if (!columns.isEmpty()) text.append(" · Spalten: ").append(String.join(" | ", columns));
        int selected = grid.selected();
        if (selected >= 0 && selected < rows) text.append(" · gewählt: Zeile ").append(selected + 1);
        List<String> actions = grid.actions();
        if (!actions.isEmpty()) text.append(" · Knöpfe in jeder Zeile: ").append(String.join(", ", actions));
        text.append('\n');
        if (rows == 0 && !grid.placeholder().isEmpty()) text.append("  ").append(grid.placeholder()).append('\n');
        list(rows, index -> String.join(" | ", grid.row(index)), text, most, from, needle);
        ContextMenu menu = grid.menu();
        List<String> commands = menu == null || rows == 0 ? List.of() : Press.entries(menu.getItems());
        if (!commands.isEmpty()) text.append("  ").append(RIGHT_CLICK).append(" auf eine Zeile: ").append(String.join(", ", commands)).append('\n');
    }

    private static void list(int rows, IntFunction<String> row, StringBuilder text, int most, int from, String needle) {
        int listed = 0;
        int index = Math.max(0, from - 1);
        for (; index < rows && listed < Math.max(1, most) && text.length() < MOST_TEXT; index++) {
            String line = row.apply(index);
            if (!needle.isEmpty() && !line.toLowerCase(Locale.ROOT).contains(needle)) continue;
            text.append("  ").append(index + 1).append(": ").append(line).append('\n');
            listed++;
        }
        if (index < rows) text.append("  … weiter mit from=").append(index + 1).append('\n');
    }

    private void describePainted(StringBuilder text, String needle, String containing) {
        List<Presentable.Item> everything = presentable.all();
        List<Presentable.Item> items;
        if (everything.isEmpty()) {
            text.append(presentable.heading()).append(": keine\n");
            return;
        }
        if (needle.isEmpty()) {
            items = presentable.items();
            text.append(presentable.heading()).append(" (").append(everything.size()).append(", zeigen mit view_point und der Id):\n");
        } else {
            items = matching(everything, needle);
            text.append(presentable.heading()).append(" mit „").append(containing.strip()).append("“ (").append(items.size())
                    .append(" von ").append(everything.size()).append(", zeigen mit view_point und der Id):\n");
        }
        int listed = 0;
        for (Presentable.Item item : items) {
            if (!needle.isEmpty() && listed >= MOST_FOUND || text.length() + item.text().length() > MOST_TEXT) break;
            text.append("  ").append(item.id()).append(" — ").append(item.text()).append('\n');
            listed++;
        }
        int rest = (needle.isEmpty() ? everything.size() : items.size()) - listed;
        if (rest <= 0) return;
        // A long list is cut, never silently: the rest is found by a search or by its id.
        if (needle.isEmpty()) {
            text.append("  … ").append(rest).append(" weitere sind hier nicht aufgeführt. containing sucht in allen, nach Art, "
                    + "Uhrzeit oder Id (z. B. containing=Doji, containing=21:37); view_point findet jede Id, auch eine nicht aufgeführte.\n");
        } else text.append("  … ").append(rest).append(" weitere; such genauer, etwa mit der Uhrzeit.\n");
    }

    // ── Settings ───────────────────────────────────────────────

    /** Sets one setting and says what it is now. */
    String set(String settingName, String value) {
        for (Presentable.Choice choice : choices) {
            if (!choice.name().equalsIgnoreCase(settingName.strip())) continue;
            MenuChoice entries = menus.get(choice);
            if (entries != null) entries.ready(choice.name(), value).run();
            String option = entries != null ? entries.value() : option(choice, value);
            if (entries == null) choice.choose().accept(option);
            return choice.name() + " steht jetzt auf „" + option + "“.";
        }
        Setting setting = needed(settingName);
        String stands = setting.set(value);
        return setting.name() + " steht jetzt auf „" + (stands.isBlank() ? Setting.EMPTY : shorten(stands, 160)) + "“.";
    }

    /**
     * What became of a value set a moment ago. A field may show what it made of it, e.g. "70 € (+10 %)" for "70", or refuse
     * it; what it refused is taken back.
     *
     * @param before what the setting stood on earlier, or null when that is not known
     * @param said   what {@link #set} answered
     */
    String became(String settingName, String value, String before, String said) {
        Setting setting = choices.stream().anyMatch(choice -> choice.name().equalsIgnoreCase(settingName.strip())) ? null
                : reader.setting(settingName).orElse(null);
        if (setting == null) return said;
        Optional<String> refusal = setting.refusal();
        if (refusal.isPresent()) {
            if (before != null && !setting.disabled()) setting.set(before.isBlank() ? Setting.EMPTY : before);
            throw new IllegalArgumentException("„" + setting.name() + "“ nimmt „" + value.strip() + "“ nicht an"
                    + (refusal.get().isBlank() ? "." : ": " + refusal.get()) + " Es steht wieder auf „" + setting.shown() + "“.");
        }
        // What is chosen from a list stands there as it was chosen, or its window is still busy with it.
        return setting.typed() ? setting.name() + " steht jetzt auf „" + shorten(setting.shown(), 160) + "“." : said;
    }

    private static String option(Presentable.Choice choice, String value) {
        return choice.options().stream().filter(candidate -> candidate.equalsIgnoreCase(value.strip())).findFirst()
                .or(() -> choice.options().stream().filter(candidate -> value.strip().length() > 1
                        && candidate.toLowerCase(Locale.ROOT).startsWith(value.strip().toLowerCase(Locale.ROOT))).findFirst())
                .orElseThrow(() -> new IllegalArgumentException("„" + choice.name() + "“ kennt „" + value + "“ nicht. Zur Wahl: "
                        + String.join(", ", choice.options()) + "."));
    }

    private Setting needed(String settingName) {
        return reader.setting(settingName).orElseThrow(() -> new IllegalArgumentException(
                "Das Fenster hat keine Einstellung „" + settingName + "“. Es gibt: " + String.join(", ",
                        Stream.concat(choices.stream().map(Presentable.Choice::name),
                                settings().stream().map(Setting::name)).toList()) + "."));
    }

    /**
     * Whether a setting is there and takes a value, without setting it.
     *
     * @param value null for whether the setting is there at all
     * @throws IllegalArgumentException in words when it is not
     */
    void check(String settingName, String value) {
        Presentable.Choice choice = choices.stream().filter(candidate -> candidate.name().equalsIgnoreCase(settingName.strip())).findFirst().orElse(null);
        if (choice != null) {
            if (value != null && menus.containsKey(choice)) menus.get(choice).ready(choice.name(), value);
            else if (value != null) option(choice, value);
            return;
        }
        Setting setting = needed(settingName);
        if (value != null) setting.check(value);
    }

    /** Whether a setting stands on this value already, read as {@link #set} reads it; false when there is no such setting. */
    boolean stands(String settingName, String value) {
        Presentable.Choice choice = choices.stream().filter(candidate -> candidate.name().equalsIgnoreCase(settingName.strip())).findFirst().orElse(null);
        if (choice == null) return reader.setting(settingName).filter(setting -> setting.stands(value)).isPresent();
        MenuChoice entries = menus.get(choice);
        return entries != null ? entries.stands(choice.name(), value) : option(choice, value).equalsIgnoreCase(choice.value());
    }

    /** Every setting by its name with what it stands on, in the order of the window. */
    Map<String, String> values() {
        Map<String, String> values = new LinkedHashMap<>();
        for (Presentable.Choice choice : choices) values.put(choice.name(), choice.value());
        for (Setting setting : settings()) values.putIfAbsent(setting.name(), setting.value());
        return values;
    }

    /** What a setting can be set to; empty for a field to type into and for a setting that is not there. */
    List<String> optionsOf(String settingName) {
        return choices.stream().filter(choice -> choice.name().equalsIgnoreCase(settingName.strip())).map(Presentable.Choice::options).findFirst()
                .or(() -> reader.setting(settingName).map(Setting::options)).orElse(List.of());
    }

    /** What a setting stands on, or null when the window has none of that name. */
    String valueOf(String settingName) {
        return choices.stream().filter(choice -> choice.name().equalsIgnoreCase(settingName.strip())).map(Presentable.Choice::value).findFirst()
                .or(() -> reader.setting(settingName).map(Setting::value)).orElse(null);
    }

    /** The choices in a menu: each submenu that holds some, and the entries that are switched on and off. */
    private void add(List<MenuItem> items, String way, String before) {
        addInside(items, way, before);
        for (MenuItem item : items) {
            if (!(item instanceof CheckMenuItem check) || check.isDisable()) continue;
            choices.add(new Presentable.Choice(before + Press.textOf(check), check.isSelected() ? "an" : "aus", List.of("an", "aus"), wanted -> {
                if (check.isSelected() == wanted.equals("an")) return;
                check.setSelected(!check.isSelected());
                check.fire();
            }, way + " > " + Press.textOf(check)));
        }
    }

    /** The submenus of a menu in the window; one the window already names itself, e.g. the interval of a chart, is not named twice. */
    private void addInside(List<MenuItem> items, String press) {
        addInside(items, press, press + ": ");
    }

    private void addInside(List<MenuItem> items, String way, String before) {
        for (MenuItem item : items) {
            if (!(item instanceof Menu sub) || sub.isDisable()) continue;
            MenuChoice entries = new MenuChoice(sub.getItems());
            String name = Press.textOf(sub);
            String where = way + " > " + name;
            if (entries.isEmpty() || choices.stream().anyMatch(known -> known.where().equalsIgnoreCase(where) || known.name().equalsIgnoreCase(name))) continue;
            Presentable.Choice choice = new Presentable.Choice(before + name, entries.value(), entries.options(),
                    wanted -> entries.ready(name, wanted).run(), where);
            choices.add(choice);
            menus.put(choice, entries);
        }
    }

    // ── Finding and pointing ───────────────────────────────────

    /** Something the window has. */
    interface Found {
        /** Frames it and says what it is. */
        String show();
    }

    /** Frames what is meant and says what it is; see the description of view_point for what a target can be. */
    String point(String target, String table) {
        return find(target, table).show();
    }

    /** Selects a row, as a click on it would, and says what is in it. */
    String select(String row, String table) {
        if (!operable) throw new IllegalArgumentException("In diesem Fenster wählt ein Berater nichts aus.");
        PanelRow found = needed(row, table);
        found.select();
        return "Ausgewählt: " + found.place() + ": " + found.text();
    }

    /** Selects a row and frames it. */
    String selectAndPoint(String row, String table) {
        String chosen = select(row, table);
        needed(row, table).show();
        return chosen;
    }

    /** @throws IllegalArgumentException in words when there is no such row */
    void checkRow(String row, String table) {
        needed(row, table);
    }

    /** A button of the window or of its frame, whoever may press it. */
    Press button(String name) {
        return reader.press(name).or(() -> frame == null ? Optional.empty() : frame.press(name))
                .orElseThrow(() -> new IllegalArgumentException("Einen Knopf „" + name + "“ gibt es in diesem Fenster nicht."));
    }

    /** What the selected row of a table says; empty while none is selected. */
    Optional<String> selected(String table) {
        return selectedRow(table).map(row -> String.join(" | ", row.texts()));
    }

    /** The selected row of a table; empty while none is selected. */
    Optional<Stagehand.Selected> selectedRow(String table) {
        return grids(table).stream().filter(grid -> grid.selected() >= 0 && grid.selected() < grid.rows()).findFirst()
                .map(grid -> new Stagehand.Selected(grid.selected() + 1, grid.row(grid.selected())));
    }

    /** How often rows of a table were handed on with a double click; -1 where selecting one is all there is to do. */
    int picks(String table) {
        return grids(table).stream().mapToInt(Grid::picks).max().orElse(-1);
    }

    void unselect(String table) {
        (table.isBlank() ? reader.grids() : reader.grid(table).stream().toList()).forEach(Grid::unselect);
    }

    /**
     * Looks for a target and leaves the window as it is, so that a tour can be checked before anybody sees it.
     *
     * @throws IllegalArgumentException in words when the window has no such thing right now
     */
    Found find(String target, String table) {
        String wanted = target.strip();
        List<String> path = List.of(wanted.split(STEP));
        if (path.size() > 1) return findOnTheWay(path, table);
        if (presentable != null) {
            // An id always leads to its item, also to one a long list left out.
            Optional<Presentable.Item> item = presentable.all().stream().filter(candidate -> candidate.id().equalsIgnoreCase(wanted)).findFirst();
            if (item.isPresent()) return () -> frame(presentable, item.get());
        }
        if (rowNumber(wanted) != null) {
            Optional<PanelRow> numbered = row(wanted, table);
            if (numbered.isPresent()) return numbered.get();
        } else {
            // What is called exactly so goes before a row that merely contains the word.
            Optional<Found> named = table.isBlank() ? named(wanted) : column(wanted, table);
            if (named.isPresent()) return named.get();
            Optional<PanelRow> row = row(wanted, table);
            if (row.isPresent()) return row.get();
        }
        return partly(wanted).or(() -> switchedOff(wanted, table)).or(() -> toChoose(wanted)).or(() -> inMenus(wanted)).orElseThrow(() -> new IllegalArgumentException("„" + wanted
                + "“ finde ich in diesem Fenster nicht. " + alike(wanted) + "view_read zeigt, was es gibt."));
    }

    /** Names of the window much like one it does not have, so that whoever asked can put the question right at once. */
    private String alike(String wanted) {
        List<String> words = words(wanted);
        List<String> names = Stream.of(choices.stream().map(Presentable.Choice::name), settings().stream().map(Setting::name),
                        reader.presses().stream().map(Press::name), reader.grids().stream().flatMap(grid -> grid.headings().stream()))
                .flatMap(all -> all).distinct()
                .filter(name -> words(name).stream().anyMatch(own -> words.stream().anyMatch(word -> own.contains(word) || word.contains(own))))
                .limit(MOST_ALIKE).toList();
        return names.isEmpty() ? "" : "Ähnlich heißen: " + String.join(", ", names) + ". ";
    }

    /** The words long enough to tell something by, in lower case. */
    private static List<String> words(String text) {
        return Stream.of(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")).filter(word -> word.length() >= 4).toList();
    }

    private List<Grid> grids(String table) {
        if (table.isBlank()) return reader.grids();
        return List.of(reader.grid(table).orElseThrow(() -> new IllegalArgumentException("Eine Tabelle „" + table.strip() + "“ gibt es in diesem Fenster nicht."
                + (reader.grids().isEmpty() ? "" : " Es gibt: " + String.join(", ", reader.grids().stream().map(Grid::name).toList()) + "."))));
    }

    /** A row by its number or by words in it; where no table has it, a card. */
    private Optional<PanelRow> row(String wanted, String table) {
        Integer number = rowNumber(wanted);
        boolean cards = !reader.cards().isEmpty() && (table.strip().equalsIgnoreCase(CARDS) || number != null && wanted.strip().toLowerCase(Locale.ROOT).startsWith("karte"));
        for (Grid grid : cards ? List.<Grid>of() : grids(table)) {
            int index = number != null ? (number >= 1 && number <= grid.rows() ? number - 1 : -1) : grid.find(wanted, 0);
            if (index >= 0) return Optional.of(new PanelRow.OfTable(grid, index));
        }
        return cards || table.isBlank() ? card(number, wanted.toLowerCase(Locale.ROOT).strip()) : Optional.empty();
    }

    private Optional<PanelRow> card(Integer number, String needle) {
        List<PanelReader.Card> cards = reader.cards();
        for (int index = 0; index < cards.size(); index++) {
            if (number != null ? number == index + 1 : cards.get(index).text().toLowerCase(Locale.ROOT).contains(needle)) {
                return Optional.of(new PanelRow.AsCard(cards.get(index), index));
            }
        }
        return Optional.empty();
    }

    private PanelRow needed(String row, String table) {
        return row(row, table).orElseThrow(() -> new IllegalArgumentException("Eine Zeile „" + row.strip() + "“ finde ich nicht."));
    }

    /** A setting, button, tab, column or the window's own button with exactly this name. */
    private Optional<Found> named(String wanted) {
        return reader.settingNamed(wanted).map(this::at)
                .or(() -> reader.pressNamed(wanted).map(this::at))
                .or(() -> tab(wanted))
                .or(() -> column(wanted, ""))
                .or(() -> choices.stream().filter(choice -> choice.name().equalsIgnoreCase(wanted) && !choice.where().isBlank()).findFirst()
                        .map(choice -> find(choice.where(), "")))
                .or(() -> menu.stream().filter(item -> Press.textOf(item).equalsIgnoreCase(wanted)).findFirst()
                        .map(item -> findOnTheWay(List.of(OPTIONS, Press.textOf(item)), "")))
                .or(() -> frame == null ? Optional.empty() : frame.pressNamed(wanted).map(this::at));
    }

    private Optional<Found> partly(String wanted) {
        Optional<Found> found = reader.setting(wanted).map(this::at).or(() -> reader.press(wanted).map(this::at));
        if (found.isPresent()) return found;
        if (presentable != null) {
            String needle = wanted.toLowerCase(Locale.ROOT);
            List<Presentable.Item> items = matching(presentable.all(), needle);
            if (!items.isEmpty()) {
                // "Doji" means the Doji before the Doji Star: an item named exactly so goes first.
                Presentable.Item best = items.stream().filter(candidate -> name(candidate).equals(needle)).findFirst().orElse(items.get(0));
                return Optional.of(() -> frame(presentable, best) + (items.size() == 1 ? "" : "\nAuf „" + wanted + "“ passen " + items.size()
                        + "; das ist nur einer davon. view_read mit containing listet alle mit ihren Ids, nimm dann die Id."));
            }
        }
        Optional<Node> word = reader.word(wanted).or(() -> frame == null ? Optional.empty() : frame.word(wanted));
        if (word.isPresent()) {
            Node node = word.get();
            return Optional.of(() -> {
                Spotlight.get().show(node, node::getLayoutBounds, null);
                return "Hervorgehoben: „" + PanelReader.textOf(node) + "“." + explained(PanelReader.helpOf(node));
            });
        }
        Optional<Found> own = frame == null ? Optional.empty() : frame.press(wanted).map(this::at);
        return own.or(() -> reader.picture(wanted).map(picture -> () -> {
            Spotlight.get().show(picture, picture::getLayoutBounds, null);
            return "Hervorgehoben: „" + picture.getAccessibleText() + "“.";
        }));
    }

    /** What can be chosen in a drop-down or a menu, e.g. "Limit" behind "Ordertyp": the user finds it there. */
    private Optional<Found> toChoose(String wanted) {
        for (Setting setting : settings()) {
            if (setting.kind().equals("switch") || Setting.exact(setting.options(), wanted) < 0) continue;
            return Optional.of(() -> at(setting).show() + " Dort steht „" + wanted + "“ zur Wahl.");
        }
        for (Presentable.Choice choice : choices) {
            if (choice.where().isBlank() || Setting.exact(choice.options(), wanted) < 0) continue;
            return Optional.of(() -> find(choice.where(), "").show() + " Dort steht „" + wanted + "“ zur Wahl.");
        }
        return Optional.empty();
    }

    /** An entry of a menu by its name alone, e.g. "Nebeneinander": who asks where it is does not know the way to it. */
    private Optional<Found> inMenus(String wanted) {
        for (Press press : reader.presses()) {
            Optional<List<String>> way = press.opensMenu() ? way(press.items(), wanted) : Optional.empty();
            if (way.isPresent()) return Optional.of(() -> openMenu(press, way.get()));
        }
        return frame == null ? Optional.empty() : way(menu, wanted).flatMap(way -> frame.pressNamed(OPTIONS).map(press -> () -> openMenu(press, way)));
    }

    /** From the first level of a menu to the entry called so. */
    private static Optional<List<String>> way(List<MenuItem> items, String wanted) {
        for (MenuItem item : items) {
            if (!item.isVisible()) continue;
            String name = Press.textOf(item);
            if (name.replaceFirst("\\s*…$", "").equalsIgnoreCase(wanted.replaceFirst("\\s*…$", ""))) return Optional.of(List.of(name));
            Optional<List<String>> inside = item instanceof Menu sub ? way(sub.getItems(), wanted) : Optional.empty();
            if (inside.isPresent()) return Optional.of(Stream.concat(Stream.of(name), inside.get().stream()).toList());
        }
        return Optional.empty();
    }

    private Optional<Found> tab(String title) {
        for (Setting setting : reader.settings()) {
            if (!(setting.node() instanceof TabPane tabs) || setting.options().stream().noneMatch(title::equalsIgnoreCase)) continue;
            for (Node header : tabs.lookupAll(".tab")) {
                if (!PanelReader.textOf(header).equalsIgnoreCase(title)) continue;
                return Optional.of(() -> {
                    Spotlight.get().show(header, header::getLayoutBounds, null);
                    return "Hervorgehoben: der Reiter „" + title + "“.";
                });
            }
        }
        return Optional.empty();
    }

    private Optional<Found> column(String heading, String table) {
        String wanted = plainHeading(heading);
        for (Grid grid : grids(table)) {
            Optional<TableColumnBase<?, ?>> column = grid.column(wanted);
            if (column.isPresent()) return Optional.of(() -> frame(grid, column.get(), wanted) + explained(Grid.about(column.get())));
        }
        return Optional.empty();
    }

    /** A column the user has switched off, for when there is nothing else of that name: it is back while it is pointed at. */
    private Optional<Found> switchedOff(String heading, String table) {
        String wanted = plainHeading(heading);
        for (Grid grid : grids(table)) {
            Optional<TableColumnBase<?, ?>> column = grid.switchedOff(wanted);
            if (column.isPresent()) return Optional.of(() -> frame(grid, column.get(), wanted)
                    + " Sie ist ausgeblendet und steht nur da, solange du darauf zeigst. Ein Rechtsklick auf die Spaltentitel blendet sie dauerhaft ein." + explained(Grid.about(column.get())));
        }
        return Optional.empty();
    }

    /** What a heading is called, also with what the list of columns says about it. */
    private static String plainHeading(String heading) {
        return heading.replaceFirst("(?i)^spalte\\s+", "").replace(Grid.NO_ROOM, "").strip();
    }

    private static String frame(Grid grid, TableColumnBase<?, ?> column, String heading) {
        // The frame before goes first, so its column gives back the room it was lent.
        Spotlight.get().clear();
        Runnable back = grid.lend(column);
        Presentable.Spot spot = grid.spot(column);
        Spotlight.get().show(spot.node(), spot.area(), back);
        return "Hervorgehoben: die Spalte „" + heading + "“ in " + grid.name() + ".";
    }

    private Found at(Setting setting) {
        return () -> {
            Presentable.Spot spot = setting.spot();
            Node found = PanelHeader.whereToFind(spot.node()), shown = whole(found);
            Spotlight.get().show(shown, shown == spot.node() ? spot.area() : shown::getLayoutBounds, null);
            return "Hervorgehoben: die Einstellung „" + setting.name() + "“ ("
                    + (setting.value().isBlank() ? Setting.EMPTY : "steht auf „" + shorten(setting.value(), 80) + "“") + ")."
                    + inMenu(found != spot.node()) + explained(setting.help().equalsIgnoreCase(setting.name()) ? "" : setting.help());
        };
    }

    /** A search field is the whole box with its magnifier, not only the part of it one writes in. */
    private static Node whole(Node field) {
        Node box = field instanceof TextInputControl ? field.getParent() : null;
        return box != null && (box.getStyleClass().contains("search-field") || box.getStyleClass().contains("global-search")) ? box : field;
    }

    /** What to say of a control for which the title bar of a narrow window has no room. */
    private static String inMenu(boolean moved) {
        return moved ? " Das Fenster ist gerade zu schmal dafür, deshalb steht das im Menü „" + OPTIONS + "“ in der Titelleiste." : "";
    }

    private Found at(Press press) {
        return () -> {
            Node node = PanelHeader.whereToFind(press.node());
            Spotlight.get().show(node, node::getLayoutBounds, null);
            return "Hervorgehoben: " + (press.kind().equals("Menü") ? "das Menü" : press.kind().equals("Link") ? "der Link" : "der Knopf")
                    + " „" + press.name() + "“" + (press.ready() ? "" : " (gerade ausgegraut)") + "."
                    + inMenu(node != press.node()) + explained(press.help().equalsIgnoreCase(press.name()) ? "" : press.help());
        };
    }

    private static String frame(Presentable presentable, Presentable.Item item) {
        // The frame before goes first, so its window lets go of what it marked before this one marks anew.
        Spotlight.get().clear();
        Presentable.Spot spot = presentable.show(item.id()).orElseThrow(() ->
                new IllegalArgumentException("„" + item.id() + "“ zeigt das Fenster nicht mehr. Lies es mit view_read neu."));
        Spotlight.get().show(spot.node(), spot.area(), presentable::release);
        return "Hervorgehoben: " + item.text();
    }

    /**
     * "Optionen > Spalten" opens a menu, "Zeile 2 > Rechtsklick > Im Chart anzeigen" the one of a table row, and
     * "Zeile 2 > Kurs" frames one cell.
     */
    private Found findOnTheWay(List<String> path, String table) {
        String first = path.get(0).strip();
        List<String> rest = path.subList(1, path.size());
        boolean rightClick = rest.get(0).strip().equalsIgnoreCase(RIGHT_CLICK);
        if (rest.size() == 1 && !rightClick) {
            Optional<Found> cell = cell(first, rest.get(0).strip(), table);
            if (cell.isPresent()) return cell.get();
        }
        if (rightClick) {
            if (!operable) throw new IllegalArgumentException("In diesem Fenster öffnet ein Berater kein Menü.");
            PanelRow row = needed(first, table);
            List<String> entries = rest.subList(1, rest.size());
            ContextMenu known = row.menu();
            // What joins a menu when it opens is found then; until it is open nobody can say that an entry is missing.
            if (known != null && !InstrumentActions.join(known)) MenuGuide.check(known.getItems(), entries);
            return () -> rightClick(row, entries);
        }
        // Of the frame's buttons only this one opens a menu; the others close or minimise the window when pressed.
        Optional<Press> own = reader.press(first).filter(Press::opensMenu).or(() -> reader.setting(first).flatMap(Setting::opener));
        Press press = own.or(() -> frame == null ? Optional.empty() : frame.pressNamed(first).filter(button -> button.name().equals(OPTIONS)))
                .orElseThrow(() -> new IllegalArgumentException("Ein Menü „" + first + "“ finde ich in diesem Fenster nicht."));
        List<MenuItem> known = own.isPresent() ? press.items() : menu;
        if (!known.isEmpty()) MenuGuide.check(known, rest);
        return () -> openMenu(press, rest);
    }

    private String rightClick(PanelRow row, List<String> entries) {
        // One menu at a time: the one opened before closes first.
        Spotlight.get().clear();
        // As the mouse would: the row of a table is chosen, then its menu opens.
        if (row instanceof PanelRow.OfTable) row.select();
        Presentable.Spot spot = row.spot();
        Node cell = row.node();
        if (cell == null) throw new IllegalArgumentException("Die Zeile ist gerade nicht zu sehen.");
        InView.bring(cell, cell.getLayoutBounds());
        MenuGuide guide = new MenuGuide(() -> Spotlight.get().dismiss());
        MenuGuide.Way way = guide.rightClick(cell, entries);
        Spotlight.get().show(spot.node(), spot.area(), guide::close);
        return opened("Rechtsklick auf " + row.place(), way);
    }

    private static String openMenu(Press press, List<String> entries) {
        Spotlight.get().clear();
        MenuGuide guide = new MenuGuide(() -> Spotlight.get().dismiss());
        Node node = press.node();
        // The menu opens where the button is, so that comes into sight first.
        InView.bring(node, node.getLayoutBounds());
        MenuGuide.Way way = guide.open((ButtonBase) node, entries);
        Spotlight.get().show(node, node::getLayoutBounds, guide::close);
        return opened("das Menü „" + press.name() + "“", way);
    }

    private static String opened(String what, MenuGuide.Way way) {
        return "Geöffnet: " + what + (way.shown().isEmpty() ? "" : ", hervorgehoben darin: " + String.join(" › ", way.shown()))
                + (way.inside().isEmpty() ? "." : ". Darin steht: " + String.join(", ", way.inside()) + ".")
                + " Auswählen muss es der Nutzer selbst.";
    }

    /** One cell of a table: a row by its number or words, and the heading of a column or the button in the row. */
    private Optional<Found> cell(String row, String heading, String table) {
        Integer number = rowNumber(row);
        for (Grid grid : grids(table)) {
            int index = number != null ? (number >= 1 && number <= grid.rows() ? number - 1 : -1) : grid.find(row, 0);
            if (index < 0 || !grid.has(heading)) continue;
            return Optional.of(() -> {
                Spotlight.get().clear();
                Runnable back = grid.lend(grid.named(heading).orElse(null));
                Presentable.Spot spot = grid.spot(index, heading).orElseThrow(() -> new IllegalArgumentException("Für die Spalte „" + heading
                        + "“ ist im Fenster gerade kein Platz."));
                Spotlight.get().show(spot.node(), spot.area(), back);
                String text = grid.text(index, heading);
                return "Hervorgehoben: „" + heading + "“ in Zeile " + (index + 1) + (text.isEmpty() ? "" : ": " + text)
                        + ". Die ganze Zeile: " + String.join(" | ", grid.row(index));
            });
        }
        return Optional.empty();
    }

    private static String explained(String help) {
        String text = shorten(help, 500);
        return help.isBlank() ? "" : " Das Programm erklärt dazu: " + text + (text.matches("(?s).*[.!?…:)]") ? "" : ".");
    }

    // ── Words ──────────────────────────────────────────────────

    /** The items that contain every word of what is looked for, in their text or as their id. */
    private static List<Presentable.Item> matching(List<Presentable.Item> items, String needle) {
        String[] words = needle.toLowerCase(Locale.ROOT).strip().split("\\s+");
        return items.stream().filter(item -> {
            if (item.id().equalsIgnoreCase(needle.strip())) return true;
            String text = item.text().toLowerCase(Locale.ROOT);
            for (String word : words) {
                if (!text.contains(word)) return false;
            }
            return true;
        }).toList();
    }

    /** What an item is called: its text up to the first bracket or separator, in lower case. */
    private static String name(Presentable.Item item) {
        String text = item.text();
        int end = text.length();
        for (String mark : new String[] {" (", " · "}) {
            int at = text.indexOf(mark);
            if (at >= 0) end = Math.min(end, at);
        }
        return text.substring(0, end).toLowerCase(Locale.ROOT).strip();
    }

    private static Integer rowNumber(String target) {
        String words = target.strip().toLowerCase(Locale.ROOT).replaceFirst("^(zeile|karte|row|nr\\.?|#)\\s*", "");
        return words.matches("\\d{1,6}") ? Integer.valueOf(words) : null;
    }

    static String shorten(String text, int most) {
        String line = text.replaceAll("\\s*\\n\\s*", " ⏎ ").strip();
        return line.length() > most ? line.substring(0, most).strip() + " …" : line;
    }
}
