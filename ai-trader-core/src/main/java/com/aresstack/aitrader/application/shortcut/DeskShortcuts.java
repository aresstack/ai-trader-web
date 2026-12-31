package com.aresstack.aitrader.application.shortcut;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WindowPlaces.Arrangement;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The commands of the trading desk that can carry a key combination, with their defaults.
 *
 * <p>Only navigation commands belong here: opening and focusing views, search, perspectives,
 * chart view and window handling. Nothing that prepares, sends, changes or cancels an order may
 * ever be bound to a global shortcut, so an unintended key press cannot trade.
 */
public final class DeskShortcuts {
    public static final String SEARCH = "search.global";
    public static final String SEARCH_ALTERNATIVE = "search.global.alternative";
    public static final String PERSPECTIVE_NEW = "perspective.new";
    public static final String PERSPECTIVE_CLOSE = "perspective.close";
    public static final String PERSPECTIVE_NEXT = "perspective.next";
    public static final String PERSPECTIVE_PREVIOUS = "perspective.previous";
    public static final String PERSPECTIVE_PREFIX = "perspective.";
    public static final String VIEW_PREFIX = "view.";
    public static final String CHART_NEW = "chart.new";
    public static final String CHART_RESET = "chart.reset";
    public static final String WINDOW_MAXIMIZE = "window.maximize";
    public static final String WINDOW_MINIMIZE = "window.minimize";
    public static final String WINDOWS_PREFIX = "windows.";
    /** Gives the perspective on screen the arrangement it came with. */
    public static final String WINDOWS_RESET = "windows.reset";
    /** The tab in front gets a window of its own; the only tab of a window goes back to the others. */
    public static final String TAB_APART = "tab.apart";
    public static final String TAB_LEFT = "tab.left";
    public static final String TAB_RIGHT = "tab.right";
    public static final String UNDO = "app.undo";
    public static final String SETTINGS = "app.settings";
    public static final String HELP = "app.help";
    /** A report of something that does not work. */
    public static final String REPORT = "app.report";
    public static final int PERSPECTIVE_SLOTS = 9;

    /** Ctrl+Shift+letter per view; letters avoid the editing and perspective combinations. */
    private static final Map<PanelKind, String> VIEW_KEYS = Map.of(PanelKind.CHART, "C", PanelKind.QUOTE, "Q",
            PanelKind.NEWS, "N", PanelKind.PORTFOLIO, "D", PanelKind.WATCHLIST, "L", PanelKind.SEARCH, "S",
            PanelKind.ORDER, "O", PanelKind.ASSISTANT, "A", PanelKind.TIMEFRAMES, "M", PanelKind.INDICES, "I");

    private DeskShortcuts() {
    }

    public static String view(PanelKind kind) {
        return VIEW_PREFIX + kind.id();
    }

    public static String perspective(int number) {
        return PERSPECTIVE_PREFIX + number;
    }

    /** Puts all windows of the middle in this order. */
    public static String arrange(Arrangement arrangement) {
        return WINDOWS_PREFIX + arrangement.name().toLowerCase(Locale.ROOT);
    }

    public static List<ShortcutAction> catalog() {
        return catalog(kind -> true);
    }

    /** @param offered whether the program has a window of this kind to open */
    public static List<ShortcutAction> catalog(java.util.function.Predicate<PanelKind> offered) {
        List<ShortcutAction> actions = new ArrayList<>();
        actions.add(new ShortcutAction(SEARCH, "Wertpapier suchen", "Suche", KeyChord.ctrl("K")));
        actions.add(new ShortcutAction(SEARCH_ALTERNATIVE, "Wertpapier suchen (zweite Belegung)", "Suche", KeyChord.ctrl("F")));
        for (PanelKind kind : PanelKind.values()) {
            if (kind == PanelKind.ORDERS || !offered.test(kind)) continue;
            String key = VIEW_KEYS.get(kind);
            actions.add(new ShortcutAction(view(kind), kind.label() + " öffnen oder fokussieren", "Ansichten",
                    key == null ? null : KeyChord.ctrlShift(key)));
        }
        actions.add(new ShortcutAction(PERSPECTIVE_NEW, "Neue Perspektive", "Perspektiven", KeyChord.ctrl("T")));
        actions.add(new ShortcutAction(PERSPECTIVE_CLOSE, "Perspektive schließen", "Perspektiven", KeyChord.ctrl("W")));
        actions.add(new ShortcutAction(PERSPECTIVE_NEXT, "Nächste Perspektive", "Perspektiven", KeyChord.ctrl("Tab")));
        actions.add(new ShortcutAction(PERSPECTIVE_PREVIOUS, "Vorherige Perspektive", "Perspektiven", KeyChord.ctrlShift("Tab")));
        for (int number = 1; number <= PERSPECTIVE_SLOTS; number++) {
            actions.add(new ShortcutAction(perspective(number), number + ". Perspektive aktivieren", "Perspektiven",
                    KeyChord.ctrl(String.valueOf(number))));
        }
        actions.add(new ShortcutAction(CHART_NEW, "Weiteren Chart öffnen", "Chart", null));
        actions.add(new ShortcutAction(CHART_RESET, "Chartansicht zurücksetzen", "Chart", KeyChord.ctrl("0")));
        for (Arrangement arrangement : Arrangement.values()) {
            actions.add(new ShortcutAction(arrange(arrangement), "Fenster anordnen: " + arrangement.label(), "Fenster",
                    KeyChord.ctrlShift(String.valueOf(arrangement.ordinal() + 1))));
        }
        actions.add(new ShortcutAction(WINDOWS_RESET, "Anordnung der Perspektive zurücksetzen", "Fenster", null));
        actions.add(new ShortcutAction(TAB_APART, "Reiter in eigenes Fenster verschieben oder zurücklegen", "Fenster", KeyChord.ctrlShift("R")));
        actions.add(new ShortcutAction(TAB_LEFT, "Reiter nach links verschieben", "Fenster", KeyChord.ctrlShift("Page Up")));
        actions.add(new ShortcutAction(TAB_RIGHT, "Reiter nach rechts verschieben", "Fenster", KeyChord.ctrlShift("Page Down")));
        actions.add(new ShortcutAction(WINDOW_MAXIMIZE, "Hauptfenster maximieren / wiederherstellen", "Fenster", KeyChord.plain("F11")));
        actions.add(new ShortcutAction(WINDOW_MINIMIZE, "Hauptfenster minimieren", "Fenster", null));
        actions.add(new ShortcutAction(UNDO, "Schließen oder Löschen rückgängig machen", "Allgemein", KeyChord.ctrl("Z")));
        actions.add(new ShortcutAction(SETTINGS, "Einstellungen öffnen", "Allgemein", KeyChord.ctrl("Comma")));
        actions.add(new ShortcutAction(HELP, "Hilfe zu diesem Fenster", "Allgemein", KeyChord.plain("F1")));
        actions.add(new ShortcutAction(REPORT, "Etwas stimmt nicht", "Allgemein", null));
        return List.copyOf(actions);
    }
}
