package demo.ui.fx.present;

import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Labeled;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TextInputControl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * One look at a window: what is in it, in words, and where each thing is. Made for one call of a tool and thrown
 * away with it, because the window may look different a moment later. On the JavaFX thread.
 */
final class Look {
    private static final int MOST_OPTIONS = 30;
    /** So many painted items a search lists at most. */
    private static final int MOST_FOUND = 60;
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

    private final String label;
    private final boolean operable;
    private final PanelReader reader;
    private final Presentable presentable;
    /** The buttons of the window's own frame: its menu, minimise, close. */
    private final PanelReader frame;
    private final List<Presentable.Choice> choices = new ArrayList<>();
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
        choices.addAll(choices(menu));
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
                        .append(options(choice.options())).append('\n');
            }
            for (Setting setting : settings) {
                text.append("  ").append(setting.name()).append(" = ").append(setting.value().isBlank() ? Setting.EMPTY : shorten(setting.value(), 160));
                if (setting.kind().equals("text")) text.append(" · Textfeld");
                else if (setting.kind().equals("switch")) text.append(" · an/aus");
                else text.append(options(setting.options()));
                if (!setting.limits().isEmpty()) text.append(" · ").append(setting.limits());
                if (setting.node().isDisabled()) text.append(" · gerade nicht wählbar");
                text.append('\n');
            }
        }
        describePresses(text);
        for (Grid grid : reader.grids()) describe(grid, text, most, from, needle);
        // Headings, figures and status lines; all of them where the window has no table to read instead.
        boolean rows = reader.grids().stream().anyMatch(grid -> grid.rows() > 0);
        String words = reader.text(rows ? 900 : 4000);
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

    private static String options(List<String> options) {
        if (options.isEmpty()) return "";
        return " · zur Wahl: " + String.join(", ", options.stream().limit(MOST_OPTIONS).map(option -> option.isBlank() ? Setting.EMPTY : option).toList())
                + (options.size() > MOST_OPTIONS ? ", … (" + options.size() + " insgesamt)" : "");
    }

    private void describePresses(StringBuilder text) {
        List<String> open = new ArrayList<>();
        // Several alike, e.g. a delete button per line, are named once.
        Map<String, Integer> alike = new LinkedHashMap<>();
        for (Press press : reader.presses()) {
            if (operable && press.allowed()) open.add(press.name() + (press.ready() ? "" : " (gerade ausgegraut)"));
            else {
                List<String> entries = press.entries();
                String name = press.name() + (entries.isEmpty() ? "" : " (Menü: " + String.join(", ", entries) + ")")
                        + (press.ready() ? "" : " (ausgegraut)");
                alike.merge(name.replaceFirst(" \\d+$", ""), 1, Integer::sum);
            }
        }
        if (!open.isEmpty()) text.append("Knöpfe, die du drücken darfst (view_press): ").append(String.join(" · ", open)).append('\n');
        List<String> names = alike.entrySet().stream().map(entry -> entry.getKey() + (entry.getValue() > 1 ? " (" + entry.getValue() + "×)" : "")).toList();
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
        int listed = 0;
        int index = Math.max(0, from - 1);
        for (; index < rows && listed < Math.max(1, most) && text.length() < MOST_TEXT; index++) {
            String line = String.join(" | ", grid.row(index));
            if (!needle.isEmpty() && !line.toLowerCase(Locale.ROOT).contains(needle)) continue;
            text.append("  ").append(index + 1).append(": ").append(line).append('\n');
            listed++;
        }
        if (index < rows) text.append("  … weiter mit from=").append(index + 1).append('\n');
        ContextMenu menu = grid.menu();
        if (menu != null && rows > 0) {
            text.append("  ").append(RIGHT_CLICK).append(" auf eine Zeile: ").append(String.join(", ", Press.entries(menu.getItems()))).append('\n');
        }
    }

    private void describePainted(StringBuilder text, String needle, String containing) {
        List<Presentable.Item> everything = presentable.all();
        List<Presentable.Item> items;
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
            String option = choice.options().stream().filter(candidate -> candidate.equalsIgnoreCase(value.strip())).findFirst()
                    .or(() -> choice.options().stream().filter(candidate -> value.strip().length() > 1
                            && candidate.toLowerCase(Locale.ROOT).startsWith(value.strip().toLowerCase(Locale.ROOT))).findFirst())
                    .orElseThrow(() -> new IllegalArgumentException("„" + choice.name() + "“ kennt „" + value + "“ nicht. Zur Wahl: "
                            + String.join(", ", choice.options()) + "."));
            choice.choose().accept(option);
            return choice.name() + " steht jetzt auf „" + option + "“.";
        }
        Setting setting = reader.setting(settingName).orElseThrow(() -> new IllegalArgumentException(
                "Das Fenster hat keine Einstellung „" + settingName + "“. Es gibt: " + String.join(", ",
                        Stream.concat(choices.stream().map(Presentable.Choice::name),
                                settings().stream().map(Setting::name)).toList()) + "."));
        setting.set(value);
        return setting.name() + " steht jetzt auf „" + shorten(setting.value(), 160) + "“.";
    }

    /** What a setting stands on, or null when the window has none of that name. */
    String valueOf(String settingName) {
        return choices.stream().filter(choice -> choice.name().equalsIgnoreCase(settingName.strip())).map(Presentable.Choice::value).findFirst()
                .or(() -> reader.setting(settingName).map(Setting::value)).orElse(null);
    }

    /** The choices in the window's menu: a submenu with one to choose, and entries to switch on and off. */
    private static List<Presentable.Choice> choices(List<MenuItem> items) {
        List<Presentable.Choice> choices = new ArrayList<>();
        for (MenuItem item : items) {
            if (!(item instanceof Menu sub) || sub.isDisable()) continue;
            List<String> names = Setting.choices(sub.getItems());
            if (names.isEmpty()) continue;
            String chosen = String.join(", ", sub.getItems().stream().filter(inside -> inside instanceof RadioMenuItem radio && radio.isSelected()
                    || inside instanceof javafx.scene.control.CheckMenuItem check && check.isSelected()).map(Press::textOf).toList());
            choices.add(new Presentable.Choice(Press.textOf(sub), chosen.isEmpty() ? "nichts" : chosen, names,
                    name -> Setting.choose(sub.getItems(), name), OPTIONS + " > " + Press.textOf(sub)));
        }
        for (MenuItem item : items) {
            if (!(item instanceof javafx.scene.control.CheckMenuItem check) || check.isDisable()) continue;
            choices.add(new Presentable.Choice(Press.textOf(check), check.isSelected() ? "an" : "aus", List.of("an", "aus"), wanted -> {
                if (check.isSelected() == wanted.equals("an")) return;
                check.setSelected(!check.isSelected());
                check.fire();
            }, OPTIONS + " > " + Press.textOf(check)));
        }
        return choices;
    }

    // ── Pointing ───────────────────────────────────────────────

    /** Frames what is meant and says what it is; see the description of view_point for what a target can be. */
    String point(String target, String table, boolean select) {
        String wanted = target.strip();
        List<String> path = List.of(wanted.split(STEP));
        if (path.size() > 1) return pointIntoMenu(path);
        if (presentable != null) {
            // An id always leads to its item, also to one a long list left out.
            Optional<Presentable.Item> item = presentable.all().stream().filter(candidate -> candidate.id().equalsIgnoreCase(wanted)).findFirst();
            if (item.isPresent()) return frame(presentable, item.get());
        }
        List<Grid> grids = table.isBlank() ? reader.grids() : reader.grid(table).map(List::of).orElse(List.of());
        Integer number = rowNumber(wanted);
        if (number != null) {
            for (Grid grid : grids) {
                if (number >= 1 && number <= grid.rows()) return frame(grid, number - 1, select);
            }
        }
        // What is called exactly so goes before a row that merely contains the word.
        if (number == null && !select && table.isBlank()) {
            Optional<String> named = named(wanted);
            if (named.isPresent()) return named.get();
        }
        if (number == null) {
            for (Grid grid : grids) {
                int row = grid.find(wanted, 0);
                if (row >= 0) return frame(grid, row, select);
            }
        }
        Optional<String> partly = partly(wanted);
        if (partly.isPresent()) return partly.get();
        throw new IllegalArgumentException("„" + wanted + "“ finde ich in diesem Fenster nicht. view_read zeigt, was es gibt.");
    }

    /** A setting, button, tab, column or the window's own button with exactly this name. */
    private Optional<String> named(String wanted) {
        return reader.settingNamed(wanted).map(Look::frame)
                .or(() -> reader.pressNamed(wanted).map(Look::frame))
                .or(() -> tab(wanted))
                .or(() -> column(wanted))
                .or(() -> choices.stream().filter(choice -> choice.name().equalsIgnoreCase(wanted) && !choice.where().isBlank()).findFirst()
                        .map(choice -> point(choice.where(), "", false)))
                .or(() -> menu.stream().filter(item -> Press.textOf(item).equalsIgnoreCase(wanted)).findFirst()
                        .map(item -> pointIntoMenu(List.of(OPTIONS, Press.textOf(item)))))
                .or(() -> frame == null ? Optional.empty() : frame.pressNamed(wanted).map(Look::frame));
    }

    private Optional<String> partly(String wanted) {
        Optional<String> found = reader.setting(wanted).map(Look::frame).or(() -> reader.press(wanted).map(Look::frame));
        if (found.isPresent()) return found;
        if (presentable != null) {
            String needle = wanted.toLowerCase(Locale.ROOT);
            List<Presentable.Item> items = matching(presentable.all(), needle);
            if (!items.isEmpty()) {
                // "Doji" means the Doji before the Doji Star: an item named exactly so goes first.
                Presentable.Item best = items.stream().filter(candidate -> name(candidate).equals(needle)).findFirst().orElse(items.get(0));
                return Optional.of(frame(presentable, best) + (items.size() == 1 ? "" : "\nAuf „" + wanted + "“ passen " + items.size()
                        + "; das ist nur einer davon. view_read mit containing listet alle mit ihren Ids, nimm dann die Id."));
            }
        }
        Optional<Node> word = reader.word(wanted).or(() -> frame == null ? Optional.empty() : frame.word(wanted));
        if (word.isPresent()) {
            Node node = word.get();
            Spotlight.get().show(node, node::getLayoutBounds, null);
            return Optional.of("Hervorgehoben: „" + PanelReader.textOf(node) + "“." + explained(PanelReader.helpOf(node)));
        }
        return frame == null ? Optional.empty() : frame.press(wanted).map(Look::frame);
    }

    private Optional<String> tab(String title) {
        for (Setting setting : reader.settings()) {
            if (!(setting.node() instanceof TabPane tabs) || setting.options().stream().noneMatch(title::equalsIgnoreCase)) continue;
            for (Node header : tabs.lookupAll(".tab")) {
                if (!PanelReader.textOf(header).equalsIgnoreCase(title)) continue;
                Spotlight.get().show(header, header::getLayoutBounds, null);
                return Optional.of("Hervorgehoben: der Reiter „" + title + "“.");
            }
        }
        return Optional.empty();
    }

    private Optional<String> column(String heading) {
        String wanted = heading.replaceFirst("(?i)^spalte\\s+", "");
        for (Grid grid : reader.grids()) {
            Optional<TableColumnBase<?, ?>> column = grid.column(wanted);
            if (column.isEmpty()) continue;
            if (!grid.shows(column.get())) throw new IllegalArgumentException("Für die Spalte „" + wanted + "“ ist im Fenster gerade kein Platz. "
                    + "Mach es breiter, etwa mit view_window und maximieren; lesen kannst du sie auch so.");
            Presentable.Spot spot = grid.spot(column.get());
            Spotlight.get().show(spot.node(), spot.area(), null);
            return Optional.of("Hervorgehoben: die Spalte „" + wanted + "“ in " + grid.name() + "." + explained(Grid.about(column.get())));
        }
        return Optional.empty();
    }

    private static String frame(Setting setting) {
        Node node = setting.node();
        Spotlight.get().show(node, node::getLayoutBounds, null);
        return "Hervorgehoben: die Einstellung „" + setting.name() + "“ (steht auf „" + shorten(setting.value(), 80) + "“)."
                + explained(setting.help().equalsIgnoreCase(setting.name()) ? "" : setting.help());
    }

    private static String frame(Press press) {
        Node node = press.node();
        Spotlight.get().show(node, node::getLayoutBounds, null);
        return "Hervorgehoben: " + (press.kind().equals("Menü") ? "das Menü" : press.kind().equals("Link") ? "der Link" : "der Knopf")
                + " „" + press.name() + "“" + (press.ready() ? "" : " (gerade ausgegraut)") + "."
                + explained(press.help().equalsIgnoreCase(press.name()) ? "" : press.help());
    }

    private String frame(Grid grid, int row, boolean select) {
        if (select) {
            if (!operable) throw new IllegalArgumentException("In diesem Fenster wählt ein Berater nichts aus.");
            grid.select(row);
        }
        Presentable.Spot spot = grid.spot(row);
        Spotlight.get().show(spot.node(), spot.area(), null);
        return "Hervorgehoben: Zeile " + (row + 1) + " in " + grid.name() + ": " + String.join(" | ", grid.row(row))
                + (select ? " (ausgewählt)" : "");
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
    private String pointIntoMenu(List<String> path) {
        // One menu at a time: the one opened before closes first.
        Spotlight.get().clear();
        String first = path.get(0).strip();
        List<String> rest = path.subList(1, path.size());
        if (rest.size() == 1 && !rest.get(0).strip().equalsIgnoreCase(RIGHT_CLICK)) {
            Optional<String> cell = cell(first, rest.get(0).strip());
            if (cell.isPresent()) return cell.get();
        }
        MenuGuide guide = new MenuGuide(() -> Spotlight.get().clear());
        MenuGuide.Way way;
        String from;
        if (rest.get(0).strip().equalsIgnoreCase(RIGHT_CLICK)) {
            if (!operable) throw new IllegalArgumentException("In diesem Fenster öffnet ein Berater kein Menü.");
            Integer number = rowNumber(first);
            Grid grid = null;
            int row = -1;
            for (Grid candidate : reader.grids()) {
                row = number != null ? (number >= 1 && number <= candidate.rows() ? number - 1 : -1) : candidate.find(first, 0);
                if (row < 0) continue;
                grid = candidate;
                break;
            }
            if (grid == null) throw new IllegalArgumentException("Eine Zeile „" + first + "“ finde ich nicht.");
            // As the mouse would: the row is chosen, then its menu opens.
            grid.select(row);
            Presentable.Spot spot = grid.spot(row);
            Node cell = grid.cell(row);
            if (cell == null) throw new IllegalArgumentException("Die Zeile ist gerade nicht zu sehen.");
            way = guide.rightClick(cell, rest.subList(1, rest.size()));
            Spotlight.get().show(spot.node(), spot.area(), guide::close);
            from = "Rechtsklick auf Zeile " + (row + 1) + " in " + grid.name();
        } else {
            // Of the frame's buttons only this one opens a menu; the others close or minimise the window when pressed.
            Press press = reader.press(first).filter(Press::opensMenu)
                    .or(() -> frame == null ? Optional.empty() : frame.pressNamed(first).filter(button -> button.name().equals(OPTIONS)))
                    .orElseThrow(() -> new IllegalArgumentException("Ein Menü „" + first + "“ finde ich in diesem Fenster nicht."));
            Node node = press.node();
            way = guide.open((ButtonBase) node, rest);
            Spotlight.get().show(node, node::getLayoutBounds, guide::close);
            from = "das Menü „" + press.name() + "“";
        }
        return "Geöffnet: " + from + (way.shown().isEmpty() ? "" : ", hervorgehoben darin: " + String.join(" › ", way.shown()))
                + (way.inside().isEmpty() ? "." : ". Darin steht: " + String.join(", ", way.inside()) + ".")
                + " Auswählen muss es der Nutzer selbst.";
    }

    /** One cell of a table: a row by its number or words, and the heading of a column or the button in the row. */
    private Optional<String> cell(String row, String heading) {
        Integer number = rowNumber(row);
        for (Grid grid : reader.grids()) {
            int index = number != null ? (number >= 1 && number <= grid.rows() ? number - 1 : -1) : grid.find(row, 0);
            if (index < 0) continue;
            Optional<Presentable.Spot> spot = grid.spot(index, heading);
            if (spot.isEmpty()) continue;
            Spotlight.get().show(spot.get().node(), spot.get().area(), null);
            String text = grid.text(index, heading);
            return Optional.of("Hervorgehoben: „" + heading + "“ in Zeile " + (index + 1) + (text.isEmpty() ? "" : ": " + text)
                    + ". Die ganze Zeile: " + String.join(" | ", grid.row(index)));
        }
        return Optional.empty();
    }

    private static String explained(String help) {
        return help.isBlank() ? "" : " Das Programm erklärt dazu: " + shorten(help, 500);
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
        String words = target.strip().toLowerCase(Locale.ROOT).replaceFirst("^(zeile|row|nr\\.?|#)\\s*", "");
        return words.matches("\\d{1,6}") ? Integer.valueOf(words) : null;
    }

    static String shorten(String text, int most) {
        String line = text.replaceAll("\\s*\\n\\s*", " ⏎ ").strip();
        return line.length() > most ? line.substring(0, most).strip() + " …" : line;
    }
}
