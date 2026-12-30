package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.many.ValueText;
import com.aresstack.aitrader.domain.Watchlist;
import demo.ui.fx.export.ExportActions;
import demo.ui.fx.workspace.DesktopContext;
import javafx.scene.Node;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;

import java.util.List;
import java.util.Optional;
import java.util.prefs.Preferences;

/**
 * Values that come to a list from elsewhere: copied in a browser, a mail or a spreadsheet, or in a file. One alone goes the way of
 * a typed one, several are shown before they join. The other way round, marked rows can be copied to another list or a spreadsheet.
 */
final class WatchPaste {
    /** The window around it. */
    interface Owner {
        /** The list in the window when the user can put values on it; else null. */
        Watchlist list();

        /** One value, to be looked up like a typed one. Only where the list in the window takes values. */
        void type(String text);

        void notice(String text);
    }

    private final Node window;
    private final DesktopContext context;
    private final Stars stars;
    private final WatchArrivals arrivals;
    private final Owner owner;

    /** @param window whatever is in the window, so that the preview opens above it */
    WatchPaste(Node window, DesktopContext context, Stars stars, WatchArrivals arrivals, Owner owner) {
        this.window = window;
        this.context = context;
        this.stars = stars;
        this.arrivals = arrivals;
        this.owner = owner;
    }

    /** What lies in the clipboard, wherever in the list the user presses the keys for it. */
    void clipboard() {
        Pasted.of(Clipboard.getSystemClipboard()).ifPresentOrElse(this::take, () -> owner.notice("In der Zwischenablage liegt kein Text."));
    }

    /** From another program, by the keys or by the mouse. */
    void take(Pasted pasted) {
        int values = count(pasted);
        if (values == 0) owner.notice("Darin steht kein Name, keine WKN und keine ISIN.");
        else if (values == 1 && owner.list() != null) owner.type(pasted.values().values().getFirst().text());
        else open(pasted, null);
    }

    /**
     * Into the empty row at the end.
     *
     * @param group the group it was opened for; null for none
     * @return false when it is one value or none, which the row takes itself
     */
    boolean intoRow(String group) {
        Optional<Pasted> pasted = Pasted.of(Clipboard.getSystemClipboard()).filter(each -> count(each) > 1);
        pasted.ifPresent(each -> open(each, group));
        return pasted.isPresent();
    }

    /** The user wants to paste something: what lies in the clipboard is shown at once when it is a list. */
    void ask() {
        open(Pasted.of(Clipboard.getSystemClipboard()).filter(each -> count(each) > 1).orElse(null), null);
    }

    /** A file is always looked at, as if it held many. */
    private static int count(Pasted pasted) {
        if (pasted.file() != null) return Integer.MAX_VALUE;
        ValueText.Content content = pasted.values();
        return content.values().size();
    }

    private void open(Pasted pasted, String group) {
        List<Watchlist> own = stars.lists().own();
        Watchlist here = owner.list();
        Watchlist chosen = here != null ? here : stars.lists().standard().orElse(own.isEmpty() ? null : own.getFirst());
        // The very list that is offered, so that it is found again among them.
        Watchlist offered = chosen == null ? null : own.stream().filter(each -> each.id().equals(chosen.id())).findFirst().orElse(null);
        new ManyValuesDialog(ExportActions.window(window), context, own, offered, group, Preferences.userNodeForPackage(WatchPaste.class), arrivals::many).open(pasted);
    }

    /** One line per value with its name, its WKN and its ISIN: other lists and spreadsheets understand it. */
    static void copy(List<WatchRow> rows) {
        if (rows.isEmpty()) return;
        ClipboardContent content = new ClipboardContent();
        content.putString(String.join("\n", rows.stream().map(WatchRow::entry)
                .map(entry -> String.join("\t", entry.instrumentName(), entry.wkn(), entry.isin())).toList()));
        Clipboard.getSystemClipboard().setContent(content);
    }
}
