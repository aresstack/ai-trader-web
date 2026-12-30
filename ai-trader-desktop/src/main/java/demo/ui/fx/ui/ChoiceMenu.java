package demo.ui.fx.ui;

import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * One choice out of a few, as a drop-down that shows the current one. An entry whose data is
 * missing is greyed out and cannot be chosen. The user's wish is kept: while it is unavailable
 * the first available entry is in effect and shown, and the wish comes back by itself once its
 * data is there.
 *
 * <p>Below the entries that are always there can stand others that come and go while the program runs, such as the
 * user's own lists ({@link #entries}), and below these what else can be done here ({@link #commands}), e.g. making
 * another list.
 */
public final class ChoiceMenu<T> extends MenuButton {
    private static final int LONGEST = 28;
    private static final double WIDEST_TIP = 420;

    /**
     * An entry that comes and goes.
     *
     * @param name  what it is called; the closed drop-down shows it alone
     * @param count what stands behind the name in the open list, e.g. "3 neu"; may be empty
     * @param tip   its tooltip, also that of the closed drop-down while it is chosen; may be empty
     */
    public record Entry<T>(T value, String name, String count, String tip) {
        public Entry {
            name = name == null ? "" : name;
            count = count == null ? "" : count;
            tip = tip == null ? "" : tip;
        }

        private String text() {
            // Two spaces end the name, so an advisor finds the entry by its name alone.
            return count.isEmpty() ? name : name + "  ·  " + count;
        }
    }

    private final Map<T, RadioMenuItem> items = new LinkedHashMap<>();
    private final List<MenuItem> fixed = new ArrayList<>();
    private final ToggleGroup group = new ToggleGroup();
    private final String purpose;
    private int longest = LONGEST;
    private Map<T, Entry<T>> entries = Map.of();
    private List<MenuItem> commands = List.of();
    /** What was told while the list was open; it waits until the list is closed. */
    private List<Entry<T>> entriesLater;
    private List<MenuItem> commandsLater;
    private T wanted;
    private Consumer<T> onChosen = value -> { };

    /** @param purpose what is chosen here, for the tooltip */
    public ChoiceMenu(String purpose) {
        this.purpose = purpose;
        getStyleClass().add("choice-menu");
        setFocusTraversable(false);
        setMinHeight(Ui.CONTROL_HEIGHT);
        setPrefHeight(Ui.CONTROL_HEIGHT);
        setMaxHeight(Ui.CONTROL_HEIGHT);
        setMinWidth(Region.USE_PREF_SIZE);
        setTooltip(new Tooltip(purpose));
        showingProperty().addListener((observable, before, showing) -> {
            if (showing) return;
            List<Entry<T>> waiting = entriesLater;
            List<MenuItem> waitingCommands = commandsLater;
            entriesLater = null;
            commandsLater = null;
            if (waiting != null) entries(waiting);
            if (waitingCommands != null) commands(waitingCommands);
        });
    }

    public ChoiceMenu<T> add(T value, String label) {
        fixed.add(item(value, label));
        rebuild();
        if (wanted == null) wanted = value;
        refresh();
        return this;
    }

    private RadioMenuItem item(T value, String label) {
        RadioMenuItem item = new RadioMenuItem(label);
        item.setToggleGroup(group);
        item.setOnAction(event -> {
            wanted = value;
            refresh();
            onChosen.accept(value());
        });
        items.put(value, item);
        return item;
    }

    /**
     * The entries that come and go, below the fixed ones and in this order. Said again they take the place of the former
     * ones and what is chosen stays chosen; when its entry has gone the first available one is chosen, without telling the
     * listener. An open list does not change under the mouse, it takes them over when it is closed.
     */
    public void entries(List<Entry<T>> wished) {
        if (isShowing()) {
            entriesLater = List.copyOf(wished);
            return;
        }
        if (List.copyOf(entries.values()).equals(wished)) return;
        items.keySet().removeAll(entries.keySet());
        entries = new LinkedHashMap<>();
        for (Entry<T> entry : wished) {
            entries.put(entry.value(), entry);
            RadioMenuItem item = item(entry.value(), entry.text());
            if (!entry.tip().isEmpty()) MenuTips.tip(item, entry.tip());
        }
        rebuild();
        if (!items.containsKey(wanted)) wanted = value();
        refresh();
    }

    /** What can be done here besides choosing, at the end of the list. As with {@link #entries}, an open list waits. */
    public void commands(List<MenuItem> wished) {
        if (isShowing()) {
            commandsLater = List.copyOf(wished);
            return;
        }
        commands = List.copyOf(wished);
        rebuild();
    }

    private void rebuild() {
        List<MenuItem> all = new ArrayList<>(fixed);
        if (!entries.isEmpty()) {
            if (!all.isEmpty()) all.add(new SeparatorMenuItem());
            entries.keySet().forEach(value -> all.add(items.get(value)));
        }
        if (!commands.isEmpty()) {
            if (!all.isEmpty()) all.add(new SeparatorMenuItem());
            all.addAll(commands);
        }
        getItems().setAll(all);
    }

    /** So many characters of the name of an {@link Entry} are shown on the closed drop-down, e.g. fewer in a narrow window. */
    public void setLongest(int characters) {
        if (longest == characters) return;
        longest = characters;
        refresh();
    }

    /** Called when the user chooses an entry, with the value then in effect. */
    public void setOnChosen(Consumer<T> handler) {
        onChosen = handler;
    }

    /** Grey an entry out, with the reason in plain words behind its name, or make it available again. */
    public void setAvailable(T value, boolean available, String label, String reason) {
        RadioMenuItem item = items.get(value);
        if (item == null) return;
        item.setDisable(!available);
        item.setText(available || reason == null || reason.isBlank() ? label : label + " (" + reason + ")");
        refresh();
    }

    public boolean available(T value) {
        RadioMenuItem item = items.get(value);
        return item != null && !item.isDisable();
    }

    /** The user's wish, also while it is not available. */
    public T wanted() {
        return wanted;
    }

    /** Set the wish without telling the listener. */
    public void setWanted(T value) {
        if (!items.containsKey(value)) return;
        wanted = value;
        refresh();
    }

    /** The entry in effect: the wish when available, else the first available one. */
    public T value() {
        if (available(wanted)) return wanted;
        for (Map.Entry<T, RadioMenuItem> entry : items.entrySet()) if (!entry.getValue().isDisable()) return entry.getKey();
        return wanted;
    }

    private void refresh() {
        T value = value();
        RadioMenuItem item = items.get(value);
        if (item == null) return;
        item.setSelected(true);
        Entry<T> entry = entries.get(value);
        String name = entry == null ? item.getText() : entry.name();
        boolean cut = entry != null && name.length() > longest;
        setText(cut ? name.substring(0, longest - 1).stripTrailing() + "…" : name);
        StringBuilder tip = new StringBuilder(purpose);
        if (cut) tip.append('\n').append(name);
        if (entry != null && !entry.tip().isEmpty()) tip.append('\n').append(entry.tip());
        if (!value.equals(wanted)) tip.append("\n„").append(plain(items.get(wanted).getText())).append("“ ist gerade nicht verfügbar.");
        Tooltip tooltip = new Tooltip(tip.toString());
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(WIDEST_TIP);
        setTooltip(tooltip);
    }

    private static String plain(String label) {
        int reason = label.indexOf(" (");
        return reason < 0 ? label : label.substring(0, reason);
    }
}
