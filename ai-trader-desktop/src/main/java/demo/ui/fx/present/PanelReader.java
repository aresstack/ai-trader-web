package demo.ui.fx.present;

import demo.ui.fx.ui.InstrumentCodeLink;
import demo.ui.fx.ui.ToggleSwitch;
import demo.ui.fx.ui.ValueChip;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.SubScene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Accordion;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Control;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Reads and operates any window through what it is built of, so a window needs no code of its own for an
 * advisor to work with it: its tables and lists become rows of text ({@link Grid}), the controls that choose
 * what they show can be set by their name ({@link Setting}), and its buttons, links and menus can be named and
 * pointed at ({@link Press}). A button does something, so pressing one is left to the user unless the window
 * handed it over ({@link AdvisorMay}).
 *
 * <p>A control is called what the user reads beside it ({@link Captions}); one without a caption by its tooltip.
 * So a window is as good for an advisor as it is for a beginner: what neither has a caption nor a tooltip,
 * neither of them understands.</p>
 *
 * <p>All methods are called on the JavaFX thread.</p>
 */
public final class PanelReader {
    /** A longer name is cut after a word. */
    private static final int LONGEST_NAME = 60;
    /** A longer first line of a tooltip says more than the name: what follows a colon, a dot or a bracket goes. */
    private static final int LONGEST_PLAIN = 44;
    /** So long the first line of a tooltip may be to go before the words that stand in an empty field. */
    private static final int LONGEST_WITH_PROMPT = 32;
    /** The address of a page: a link that shows nothing else has no name of its own. */
    private static final Pattern ADDRESS = Pattern.compile("[a-zA-Z][a-zA-Z0-9+.-]*://\\S+");
    /** Buttons that say how far back something reaches, e.g. "Heute", "5 Tage", "1 Jahr". */
    private static final Pattern SPAN = Pattern.compile("(?i)heute|gestern|max(imum|\\.)?|alles|gesamt|seit jahresanfang|(1|\\d+|ein|eine) ?"
            + "(t|w|m|j|min|std|minuten?|stunden?|tage?|wochen?|monate?|quartale?|jahre?)\\.?");

    private final List<Grid> grids = new ArrayList<>();
    private final List<Setting> settings = new ArrayList<>();
    /** The buttons of which one is pressed at a time: read as one setting, and each still found by its own name. */
    private final List<Setting> members = new ArrayList<>();
    private final List<Press> presses = new ArrayList<>();
    /** The labels and texts outside tables and controls, in the order the window is built. */
    private final List<Node> words = new ArrayList<>();
    /** Pictures with a description for someone who cannot see them, e.g. that of an advisor. */
    private final List<Node> pictures = new ArrayList<>();
    private final List<Card> cards = new ArrayList<>();
    /** Longer texts to read, e.g. the article of a headline. */
    private final List<TextInputControl> passages = new ArrayList<>();
    /** Labels that name a control or stand on a card: they are read with it and not a second time as text. */
    private final Set<Node> captions = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Predicate<Node> left;
    private boolean painted;
    private boolean loading;

    /** Reads what the given nodes hold right now; e.g. a window's content and the controls in its header. */
    public PanelReader(List<Node> roots) {
        this(roots, node -> false);
    }

    /** @param left what is left out with everything inside it, e.g. the windows when the main window itself is read */
    PanelReader(List<Node> roots, Predicate<Node> left) {
        this.left = left;
        for (Node root : roots) {
            if (root != null) walk(root);
        }
        nameAll();
    }

    public List<Grid> grids() {
        return grids;
    }

    public List<Setting> settings() {
        return settings;
    }

    /** The buttons, links and menus of commands. */
    public List<Press> presses() {
        return presses;
    }

    /** Long texts the window shows to read, e.g. an article. */
    List<TextInputControl> passages() {
        return passages;
    }

    /** One row of a list that is drawn as cards; it says so with {@link AccessibleRole#LIST_ITEM}. */
    record Card(Parent node, String text) {
    }

    /** The rows the window draws as cards, in their order. */
    List<Card> cards() {
        return cards;
    }

    /** Whether a turning wheel says that the window is still fetching something. */
    boolean loading() {
        return loading;
    }

    /** What the window says outside its tables and cards: headings, figures, status lines; at most so many characters. */
    public String text(int most) {
        return text(most, List.of());
    }

    /** @param told what is read anyway, e.g. the items of a picture: labels that only repeat one of them are left out */
    String text(int most, List<String> told) {
        StringBuilder text = new StringBuilder();
        Set<Node> repeating = repeating(told.stream().map(item -> item.toLowerCase(Locale.ROOT)).toList());
        Node before = null;
        for (Node node : words) {
            if (captions.contains(node) || repeating.contains(node)) continue;
            String own = own(node);
            if (text.length() + own.length() > most) {
                text.append(" …");
                break;
            }
            // "Geld: 100,99 · Brief: 101,03": a figure stays with its name.
            if (text.length() > 0) text.append(before != null && pair(before, node) ? (own(before).endsWith(":") ? " " : ": ") : " · ");
            text.append(own);
            before = node;
        }
        return text.toString();
    }

    /**
     * The labels that say nothing beyond one of these texts. What stands together goes together, so no figure loses
     * its name; a single word such as "Dienstag" stands in many a text by chance and goes only with its neighbours.
     */
    private Set<Node> repeating(List<String> told) {
        if (told.isEmpty()) return Set.of();
        Map<Node, List<String>> groups = new IdentityHashMap<>();
        for (Node node : words) {
            if (captions.contains(node)) continue;
            for (Node at = node.getParent(); at != null; at = at.getParent()) groups.computeIfAbsent(at, key -> new ArrayList<>()).add(own(node).toLowerCase(Locale.ROOT));
        }
        Map<Node, Boolean> known = new IdentityHashMap<>();
        Set<Node> repeating = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Node node : words) {
            Node together = node.getParent();
            while (together != null && groups.containsKey(together) && few(groups.get(together))) together = together.getParent();
            List<String> group = together == null ? null : groups.get(together);
            if (group != null && known.computeIfAbsent(together, key -> told.stream().anyMatch(item -> group.stream().allMatch(own -> within(item, own))))) {
                repeating.add(node);
            }
        }
        return repeating;
    }

    private static boolean few(List<String> group) {
        return group.size() == 1 && !group.get(0).contains(" ");
    }

    /** Whether the words stand in the text as they are: "9,5" is neither in "19,5" nor in "9,50". */
    private static boolean within(String text, String words) {
        return text.contains(words) && Pattern.compile("(?<![\\p{L}\\p{N}]|\\d[.,])" + Pattern.quote(words) + "(?![\\p{L}\\p{N}]|[.,]\\d)").matcher(text).find();
    }

    /** The label or text that contains the words, the shortest such; for pointing at a figure or a heading. */
    public Optional<Node> word(String wanted) {
        String needle = wanted.toLowerCase(Locale.ROOT).strip();
        Node best = null;
        for (Node node : words) {
            String own = own(node);
            if (own.toLowerCase(Locale.ROOT).contains(needle) && (best == null || own.length() < own(best).length())) best = node;
        }
        return Optional.ofNullable(best);
    }

    /** The picture whose description contains the words; for pointing at what is neither a control nor a text. */
    Optional<Node> picture(String wanted) {
        String needle = wanted.toLowerCase(Locale.ROOT).strip();
        return pictures.stream().filter(node -> node.getAccessibleText().toLowerCase(Locale.ROOT).contains(needle)).findFirst();
    }

    /**
     * Whether the window paints a picture, e.g. a map or a chart. What is in a picture only the window itself
     * can say ({@link Presentable}); without that an advisor sees that there is one and no more.
     */
    public boolean painted() {
        return painted;
    }

    /** The table with this name or id, or else the only one whose name contains the words; the first one for no name. */
    public Optional<Grid> grid(String name) {
        if (name == null || name.isBlank()) return grids.stream().findFirst();
        String wanted = name.strip();
        return grids.stream().filter(grid -> grid.name().equalsIgnoreCase(wanted)).findFirst()
                .or(() -> grids.stream().filter(grid -> grid.id().equalsIgnoreCase(wanted)).findFirst())
                .or(() -> onlyOne(grids, wanted, Grid::name));
    }

    /** The control with exactly this name, or with this tooltip, prompt or id. */
    Optional<Setting> settingNamed(String name) {
        String wanted = name == null ? "" : name.strip();
        return each().filter(setting -> setting.name().equalsIgnoreCase(wanted)).findFirst()
                .or(() -> each().filter(setting -> setting.aliases().stream().anyMatch(wanted::equalsIgnoreCase)).findFirst())
                .or(() -> Setting.instrument(wanted) ? each().filter(setting -> setting.name().equals(Setting.INSTRUMENT)).findFirst() : Optional.empty());
    }

    /** As {@link #settingNamed}, or else the only control whose name contains the words. */
    public Optional<Setting> setting(String name) {
        Optional<Setting> exact = settingNamed(name);
        return exact.isPresent() ? exact : onlyOne(each().toList(), name, setting -> setting.name() + " " + String.join(" ", setting.aliases()));
    }

    /** Every control, also the single buttons of those that are read as one. */
    private Stream<Setting> each() {
        return Stream.concat(settings.stream(), members.stream());
    }

    /** The button, link or menu with exactly this name. */
    Optional<Press> pressNamed(String name) {
        String wanted = name == null ? "" : name.strip();
        return presses.stream().filter(press -> press.name().equalsIgnoreCase(wanted)).findFirst();
    }

    /** As {@link #pressNamed}, or else the only one whose name contains the words. */
    public Optional<Press> press(String name) {
        Optional<Press> exact = pressNamed(name);
        return exact.isPresent() ? exact : onlyOne(presses, name, Press::name).or(() -> onlyOne(presses, name, Press::help));
    }

    private static <T> Optional<T> onlyOne(List<T> things, String name, Function<T, String> words) {
        String wanted = name == null ? "" : name.toLowerCase(Locale.ROOT).strip();
        if (wanted.length() < 3) return Optional.empty();
        List<T> partly = things.stream().filter(thing -> words.apply(thing).toLowerCase(Locale.ROOT).contains(wanted)).toList();
        return partly.size() == 1 ? Optional.of(partly.get(0)) : Optional.empty();
    }

    // ── What the window is built of ────────────────────────────

    private void walk(Node node) {
        if (!node.isVisible() || left.test(node)) return;
        if (node instanceof TableView || node instanceof ListView || node instanceof TreeTableView || node instanceof TreeView) {
            grids.add(new Grid((Control) node));
        } else if (node instanceof TextInputControl field) {
            text(field);
        } else if (node instanceof ColorPicker) {
            return;
        } else if (node instanceof ComboBoxBase || node instanceof ChoiceBox || node instanceof Spinner || node instanceof Slider
                || node instanceof ToggleSwitch) {
            setting(node);
        } else if (node instanceof MenuButton menu) {
            // A menu that holds a choice is a setting; a menu of commands is a row of buttons.
            if (AdvisorMay.choice(menu) != null || menu.getItems().stream().anyMatch(item -> item instanceof RadioMenuItem || item instanceof CheckMenuItem)) setting(menu);
            else press(menu);
        } else if (node instanceof ValueChip chip) {
            if (!new MenuChoice(chip.items()).isEmpty()) setting(chip);
            else press(chip);
        } else if (node instanceof ToggleButton || node instanceof CheckBox || node instanceof InstrumentCodeLink
                || AdvisorMay.choice(node) != null) {
            setting(node);
        } else if (node instanceof ButtonBase button) {
            press(button);
        } else if (node instanceof TabPane tabs) {
            if (tabs.getTabs().size() > 1) setting(tabs);
            // Only the chosen tab is on screen; the others are read after they were chosen.
            Tab chosen = tabs.getSelectionModel().getSelectedItem();
            if (chosen != null && chosen.getContent() != null) walk(chosen.getContent());
        } else if (node instanceof TitledPane pane) {
            // A part of the window that folds: folded, its content is not on screen.
            if (pane.isCollapsible()) setting(pane);
            else if (pane.getText() != null && !pane.getText().isBlank()) words.add(pane);
            if (pane.isExpanded() && pane.getContent() != null) walk(pane.getContent());
        } else if (node instanceof Accordion accordion) {
            accordion.getPanes().forEach(this::walk);
        } else if (node instanceof ScrollPane scroll) {
            if (scroll.getContent() != null) walk(scroll.getContent());
        } else if (node instanceof SplitPane split) {
            split.getItems().forEach(this::walk);
        } else if (node instanceof ToolBar bar) {
            bar.getItems().forEach(this::walk);
        } else if (node instanceof ProgressIndicator progress) {
            if (progress.getProgress() < 1) loading = true;
        } else if (node instanceof ScrollBar) {
            return;
        } else if (node instanceof Canvas canvas) {
            if (canvas.getWidth() >= 200 && canvas.getHeight() >= 120) painted = true;
        } else if (node instanceof SubScene) {
            painted = true;
        } else if (node instanceof Labeled labeled) {
            if (labeled.getText() != null && !labeled.getText().isBlank()) words.add(labeled);
            if (labeled.getGraphic() != null) walk(labeled.getGraphic());
        } else if (node instanceof Text text) {
            if (text.getText() != null && !text.getText().isBlank()) words.add(text);
        } else if (node instanceof Parent parent) {
            if (parent.getAccessibleText() != null && !parent.getAccessibleText().isBlank()) pictures.add(parent);
            int before = words.size();
            for (Node child : parent.getChildrenUnmodifiable()) walk(child);
            if (parent.getAccessibleRole() == AccessibleRole.LIST_ITEM) {
                List<Node> on = words.subList(before, words.size());
                cards.add(new Card(parent, String.join(" | ", on.stream().map(PanelReader::own).toList())));
                captions.addAll(on);
            }
        }
    }

    private void text(TextInputControl field) {
        // The editor of a drop-down or spinner belongs to that control, not to the window.
        if (field.getParent() instanceof ComboBoxBase || field.getParent() instanceof Spinner) return;
        // What is typed blind stays unseen: never read, never set, not even named.
        if (field instanceof PasswordField) return;
        if (field.isEditable()) setting(field);
        else if (field.getText() != null && !field.getText().isBlank()) passages.add(field);
    }

    private void setting(Node node) {
        List<String> aliases = new ArrayList<>();
        for (String other : new String[] {tip(node), node.getAccessibleText(), prompt(node), node.getId()}) {
            if (other != null && !other.isBlank()) aliases.add(other.strip());
        }
        settings.add(new Setting(node, helpOf(node), aliases));
    }

    private void press(ButtonBase node) {
        // A button nobody could name, e.g. the arrow inside a control, is none of the window's.
        if (nameOfButton(node).isEmpty()) return;
        presses.add(new Press(node, helpOf(node)));
        // A star says in its tooltip what it does; "Stern" is what people call it.
        if (node.getAccessibleText() != null && !node.getAccessibleText().isBlank()) pictures.add(node);
    }

    // ── Names ──────────────────────────────────────────────────

    private void nameAll() {
        List<Node> nodes = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Grid grid : grids) {
            Captions.Caption caption = grid.control().getParent() instanceof VBox ? Captions.of(grid.control()) : null;
            String plain = grid.control() instanceof ListView ? "Liste" : grid.control() instanceof TreeView ? "Baum" : "Tabelle";
            // The only table of a window needs no name of its own; several are told apart as well as can be.
            names.add(firstNonBlank(grid.control().getAccessibleText(), caption == null ? null : caption.text(),
                    grids.size() == 1 ? plain : grid.id(), plain));
            if (caption != null) captions.addAll(caption.labels());
            nodes.add(grid.control());
        }
        List<Named> unique = unique(nodes, names);
        for (int i = 0; i < grids.size(); i++) grids.get(i).name(unique.get(i).whole());

        nodes.clear();
        names.clear();
        for (Setting setting : settings) {
            names.add(nameOfSetting(setting.node()));
            nodes.add(setting.node());
        }
        unique = unique(nodes, names);
        for (int i = 0; i < settings.size(); i++) settings.get(i).name(unique.get(i).whole());
        join();

        nodes.clear();
        names.clear();
        for (Press press : presses) {
            names.add(nameOfButton((ButtonBase) press.node()));
            nodes.add(press.node());
        }
        unique = unique(nodes, names);
        for (int i = 0; i < presses.size(); i++) presses.get(i).name(unique.get(i));
    }

    /** Buttons of which one is pressed at a time become one setting, in the place of the first of them. */
    private void join() {
        Map<ToggleGroup, List<Setting>> groups = new LinkedHashMap<>();
        for (Setting setting : settings) {
            if (setting.node() instanceof ToggleButton button && button.getToggleGroup() != null) {
                groups.computeIfAbsent(button.getToggleGroup(), key -> new ArrayList<>()).add(setting);
            }
        }
        groups.values().removeIf(group -> group.size() < 2);
        if (groups.isEmpty()) return;
        List<Node> nodes = new ArrayList<>();
        List<String> names = new ArrayList<>();
        Map<Setting, Setting> joined = new LinkedHashMap<>();
        groups.forEach((buttons, group) -> {
            Setting whole = new Setting(group);
            whole.name(nameOfGroup(buttons, group));
            for (Setting member : group) joined.put(member, whole);
            members.addAll(group);
        });
        List<Setting> read = new ArrayList<>(new LinkedHashSet<>(settings.stream().map(setting -> joined.getOrDefault(setting, setting)).toList()));
        settings.clear();
        settings.addAll(read);
        for (Setting setting : settings) {
            nodes.add(setting.node());
            names.add(setting.name());
        }
        List<Named> unique = unique(nodes, names);
        for (int i = 0; i < settings.size(); i++) settings.get(i).name(unique.get(i).whole());
    }

    /** What is chosen with a row of buttons: as the window or the label before it says, or else what the buttons have in common. */
    private String nameOfGroup(ToggleGroup buttons, List<Setting> group) {
        String told = AdvisorMay.name(buttons);
        if (told != null) return told;
        Captions.Caption caption = Captions.of(group.get(0).node());
        if (caption != null) {
            captions.addAll(caption.labels());
            return caption.text();
        }
        return group.stream().allMatch(member -> SPAN.matcher(member.name()).matches()) ? "Zeitraum" : "Auswahl";
    }

    private String nameOfSetting(Node node) {
        String own = node instanceof ToggleSwitch ? textOf(node)
                : node instanceof ToggleButton || node instanceof CheckBox || node instanceof TitledPane
                ? spoken(((Labeled) node).getText()) : null;
        if (own != null && !own.isBlank()) return own;
        if (node instanceof InstrumentCodeLink) return Setting.INSTRUMENT;
        if (node.getAccessibleText() != null && !node.getAccessibleText().isBlank()) return node.getAccessibleText();
        // A chip shows its value and says in its tooltip what it chooses; the words before it are about something else.
        if (node instanceof ValueChip && tip(node) != null) return tip(node);
        Captions.Caption caption = node instanceof TabPane ? null : Captions.of(node);
        // "Demo AG" before the drop-down that stands on "Demo AG (DEMO1)" is a title and names nothing.
        if (caption != null && !(node instanceof ComboBoxBase && new Setting(node, "", List.of()).value().startsWith(caption.text()))) {
            captions.addAll(caption.labels());
            return caption.text();
        }
        String tip = tip(node), prompt = prompt(node);
        // "Suchen" in the field names it better than a tooltip that explains how the search works.
        boolean explains = tip != null && tip.length() > LONGEST_WITH_PROMPT && prompt != null && !prompt.isBlank();
        return firstNonBlank(explains ? prompt : tip, prompt, node instanceof TabPane ? "Reiter" : readable(node.getId()),
                node instanceof TextInputControl ? "Textfeld" : node instanceof DatePicker ? "Datum"
                : node instanceof ToggleButton || node instanceof CheckBox || node instanceof ToggleSwitch ? "Schalter" : "Auswahl");
    }

    private static String nameOfButton(ButtonBase button) {
        // A value on a button, e.g. "5 min", says what is chosen and not what the button is for.
        String own = button instanceof ValueChip ? null : spoken(AdvisorMay.words(button)), help = helpOf(button), told = button.getAccessibleText();
        // "https://www.example.com/aktien/…" is an address nobody says aloud: what else is said of the link names it, or its site.
        String name = firstNonBlank(address(own) ? null : own, address(help) ? null : tip(button), address(told) ? null : told);
        if (!name.isEmpty()) return name;
        for (String said : new String[] {own, help, told}) if (address(said)) return site(said);
        return firstNonBlank(button.getText(), readable(button.getId()));
    }

    private static boolean address(String text) {
        return text != null && ADDRESS.matcher(text.strip()).matches();
    }

    /** "Quelle example.com" for the address of a page there. */
    private static String site(String address) {
        String host = address.strip().replaceFirst("^[a-zA-Z][a-zA-Z0-9+.-]*://", "").replaceFirst("[/?#].*$", "").replaceFirst("^www\\.", "");
        return "Quelle " + host;
    }

    /** A text that says something: not a lone sign such as "+" or an arrow. */
    private static String spoken(String text) {
        return text != null && text.codePoints().filter(Character::isLetter).count() >= 2 ? text : null;
    }

    /** An id as words, e.g. "order-type" as "order type"; ids that only number things say nothing. */
    private static String readable(String id) {
        return id == null || id.isBlank() ? null : id.replace('-', ' ').replace('_', ' ').strip();
    }

    /**
     * What something is called.
     *
     * @param plain without what tells it apart
     * @param part  the part of the window that tells it apart from others called the same; empty when none does
     */
    record Named(String plain, String part, String whole) {
    }

    /** The same name twice is told apart by the part of the window it stands in, or else numbered. */
    private static List<Named> unique(List<Node> nodes, List<String> names) {
        Map<String, List<Integer>> same = new LinkedHashMap<>();
        List<Named> told = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i).replace('\n', ' ').strip();
            told.add(new Named(name, "", name));
            same.computeIfAbsent(name.toLowerCase(Locale.ROOT), key -> new ArrayList<>()).add(i);
        }
        for (List<Integer> group : same.values()) {
            if (group.size() < 2) continue;
            List<String> parts = group.stream().map(i -> section(nodes.get(i))).toList();
            int numbered = 0;
            for (int n = 0; n < group.size(); n++) {
                String part = parts.get(n), name = told.get(group.get(n)).plain();
                if (part != null && Collections.frequency(parts, part) == 1) told.set(group.get(n), new Named(name, part, name + " (" + part + ")"));
                else if (++numbered > 1) told.set(group.get(n), new Named(name, "", name + " " + numbered));
            }
        }
        return told;
    }

    /** The heading of the part of a window a control stands in, or null. */
    private static String section(Node node) {
        for (Parent at = node.getParent(); at != null; at = at.getParent()) {
            if (at instanceof TitledPane pane && pane.getText() != null && !pane.getText().isBlank()) return pane.getText().strip();
            if (at instanceof Control || at.getChildrenUnmodifiable().isEmpty()) continue;
            Node first = at.getChildrenUnmodifiable().get(0);
            // The heading stands first, alone or in a row with what belongs to it, e.g. a card's menu.
            Stream<Node> row = first instanceof HBox header ? Stream.concat(Stream.of(first), header.getChildren().stream()) : Stream.of(first);
            Optional<String> heading = row.filter(PanelReader::heading).map(label -> ((Label) label).getText().strip()).findFirst();
            if (heading.isPresent()) return heading.get();
        }
        return null;
    }

    private static boolean heading(Node node) {
        return node instanceof Label label && label.isVisible() && label.getText() != null && !label.getText().isBlank()
                && label.getStyleClass().stream().anyMatch(style -> style.contains("title") || style.contains("heading"));
    }

    static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) return candidate;
        }
        return "";
    }

    private static String prompt(Node node) {
        String prompt = node instanceof TextInputControl field ? field.getPromptText()
                : node instanceof ComboBoxBase<?> combo ? combo.getPromptText() : null;
        return prompt == null || prompt.isBlank() ? null : nameIn(prompt);
    }

    private static String tip(Node node) {
        String all = helpOf(node);
        return all.isEmpty() ? null : nameIn(all);
    }

    /**
     * What a tooltip calls its control: its first line without the shortcut ("Suchen  Strg+K") and without what
     * explains it ("Neue Antworten werden vorgelesen · Klick: nicht mehr vorlesen").
     */
    static String nameIn(String tooltip) {
        String name = tooltip.strip().split("\n", 2)[0].strip().replaceFirst("\\s{2,}.*$", "")
                .replaceFirst("\\s*\\((Strg|Umschalt|Alt|Enter|Entf|Esc|F\\d)[^)]*\\)$", "")
                .replaceFirst("\\s*\\([^)]{12,}\\)?$", "");
        if (name.length() <= LONGEST_PLAIN) return name;
        int end = name.length();
        for (String mark : new String[] {" · ", "; ", ": ", ". ", " (", " – "}) {
            int at = name.indexOf(mark);
            if (at >= 8) end = Math.min(end, at);
        }
        name = name.substring(0, end).strip();
        if (name.length() <= LONGEST_NAME) return name;
        int word = name.lastIndexOf(' ', LONGEST_NAME);
        return name.substring(0, word < 20 ? LONGEST_NAME : word).replaceFirst("[,;:]$", "").strip() + " …";
    }

    /** What the program explains about a node when the mouse rests on it; empty when it says nothing. */
    static String helpOf(Node node) {
        Tooltip tooltip = node instanceof Control control ? control.getTooltip() : null;
        if (tooltip == null && node.hasProperties() && node.getProperties().get("javafx.scene.control.Tooltip") instanceof Tooltip installed) {
            tooltip = installed;
        }
        return tooltip == null || tooltip.getText() == null ? "" : tooltip.getText().strip();
    }

    // ── Words ──────────────────────────────────────────────────

    private static String own(Node node) {
        String text = node instanceof Labeled labeled ? AdvisorMay.words(labeled) : ((Text) node).getText();
        return text == null ? "" : text.replace('\n', ' ').strip();
    }

    /** A name and its value side by side in one row of a grid. */
    private static boolean pair(Node name, Node value) {
        if (!(name.getParent() instanceof GridPane grid) || value.getParent() != grid) return false;
        int column = at(GridPane.getColumnIndex(name));
        return column % 2 == 0 && at(GridPane.getColumnIndex(value)) == column + 1
                && at(GridPane.getRowIndex(name)) == at(GridPane.getRowIndex(value));
    }

    private static int at(Integer index) {
        return index == null ? 0 : index;
    }

    /** Every word a node shows, left to right as it is built. */
    static String textOf(Node node) {
        StringBuilder words = new StringBuilder();
        collect(node, words);
        return words.toString().replace('\n', ' ').strip();
    }

    private static void collect(Node node, StringBuilder words) {
        if (!node.isVisible()) return;
        if (node instanceof Labeled labeled) {
            // The text of a label is drawn by a Text node of its skin; only its graphic can add words.
            String own = Objects.requireNonNullElse(AdvisorMay.words(labeled), "").strip();
            String drawn = labeled.getGraphic() == null || labeled.getContentDisplay() == ContentDisplay.TEXT_ONLY ? "" : textOf(labeled.getGraphic());
            // A cell that draws its words itself keeps them as its text too, for sorting and copying: they are read once.
            if (!drawn.isEmpty() && (labeled.getContentDisplay() == ContentDisplay.GRAPHIC_ONLY || drawn.contains(own))) add(drawn, words);
            else {
                add(own, words);
                if (!own.contains(drawn)) add(drawn, words);
            }
        } else if (node instanceof Text text) {
            add(text.getText(), words);
        } else if (node instanceof TextInputControl field) {
            if (!(field instanceof TextArea) && !(field instanceof PasswordField)) add(field.getText(), words);
        } else if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) collect(child, words);
        }
    }

    private static void add(String own, StringBuilder words) {
        if (own == null || own.isBlank()) return;
        if (words.length() > 0) words.append(' ');
        words.append(own.strip());
    }
}
