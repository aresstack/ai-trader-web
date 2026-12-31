package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.watchlist.Personal;
import com.aresstack.aitrader.application.watchlist.PersonalBook;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.watchlist.WishPrice;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.notify.NoticeCenter;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.stage.Popup;
import javafx.stage.PopupWindow;
import javafx.stage.Screen;
import javafx.stage.Window;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Writing notes and wish prices right in a watchlist: opens the {@link NoteSlip} at a row and keeps what was written on it. As
 * with a cell of a spreadsheet, Enter and a click elsewhere keep it, Escape forgets it, and what was deleted can be brought back.
 */
final class WatchNotes {
    private static final double GAP = 2, EDGE = 8;

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final WatchDesk desk;
    private final Consumer<String> notice;
    private Popup popup;
    private NoteSlip slip;
    /** What is written goes one after the other. */
    private CompletableFuture<Void> writing = CompletableFuture.completedFuture(null);

    /** @param notice tells the user in the window what did not work */
    WatchNotes(DesktopContext context, FxWorkspace workspace, WatchDesk desk, Consumer<String> notice) {
        this.context = context;
        this.workspace = workspace;
        this.desk = desk;
        this.notice = notice;
    }

    private PersonalBook book() {
        return desk.book();
    }

    /**
     * Opens the slip of a value below its row.
     *
     * @param at    the row, or the cell of it the user has clicked
     * @param price whether the keyboard begins at the price, not at the note
     */
    void open(WatchRow row, Node at, boolean price) {
        close();
        if (row == null || row.isHead()) return;
        // Whoever goes on writing at the same value finds what he has just written.
        if (writing.isDone()) show(row, at, price);
        else writing.whenComplete((done, failure) -> Platform.runLater(() -> show(row, at, price)));
    }

    private void show(WatchRow row, Node at, boolean price) {
        close();
        if (at == null || at.getScene() == null || at.getScene().getWindow() == null) return;
        Popup window = new Popup();
        NoteSlip opened = new NoteSlip(row, book(), new NoteSlip.Owner() {
            @Override public void keep() {
                if (slip != null && !slip.problem().isEmpty()) slip.back();
                else close();
            }

            @Override public void forget() {
                slip = null;
                close();
            }

            @Override public void others() {
                close();
                InstrumentTransfer value = WatchTransfers.of(row);
                workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.STOCK_BRIEFING, value.instrument(), value.listing()));
            }
        });
        window.setAutoHide(true);
        // The click that ends the writing does what it was meant for.
        window.setConsumeAutoHidingEvents(false);
        window.setHideOnEscape(false);
        window.setAutoFix(false);
        // Its edges count, not those of its shadow.
        window.setAnchorLocation(PopupWindow.AnchorLocation.CONTENT_TOP_LEFT);
        window.getContent().add(opened);
        // However it goes, by a click elsewhere or with its window: only who says so loses what he has written.
        window.setOnHidden(event -> {
            opened.closed();
            if (slip != opened) return;
            slip = null;
            popup = null;
            keep(row, opened);
        });
        slip = opened;
        popup = window;
        place(window, opened, at);
        // Only now is there a window that can have the keyboard.
        Platform.runLater(() -> opened.focus(price));
    }

    /** Below the row, or above it where the screen ends, and never beyond the program's own window. */
    private static void place(Popup popup, NoteSlip slip, Node at) {
        Bounds row = at.localToScreen(at.getLayoutBounds());
        Window around = at.getScene().getWindow();
        popup.show(at, row.getMinX(), row.getMaxY() + GAP);
        // Only now does it know its size.
        Rectangle2D screen = Screen.getScreensForRectangle(row.getMinX(), row.getMinY(), 1, 1).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        double left = Math.max(screen.getMinX(), around.getX()) + EDGE, right = Math.min(screen.getMaxX(), around.getX() + around.getWidth()) - EDGE;
        popup.setAnchorX(Math.max(left, Math.min(row.getMinX(), right - slip.getWidth())));
        double lowest = screen.getMaxY() - EDGE - slip.getHeight(), above = row.getMinY() - GAP - slip.getHeight();
        popup.setAnchorY(row.getMaxY() + GAP <= lowest ? row.getMaxY() + GAP : above >= screen.getMinY() ? above : lowest);
    }

    /** Whether the user is writing right now. */
    boolean writing() {
        return popup != null && popup.isShowing();
    }

    /** The slip on screen; null for none. */
    NoteSlip slip() {
        return writing() ? slip : null;
    }

    /** Puts the slip away; what is written on it is kept. */
    void close() {
        if (popup == null) return;
        Popup open = popup;
        open.hide();
        popup = null;
    }

    // ── Keeping it ─────────────────────────────────────────────

    private void keep(WatchRow row, NoteSlip written) {
        Personal before = written.before();
        WishPrice wish = before.wish();
        String problem = written.problem();
        if (problem.isEmpty()) wish = written.wish();
        else notice.accept(problem + " Er bleibt, wie er war.");
        write(row.value(), before, new Personal(written.note(), wish, problem.isEmpty() ? written.alarm() : before.alarm()));
    }

    /** A click on the bell: an alarm on the wish price, or none any more. */
    void alarm(WatchRow row) {
        Watched value = row.value();
        write(() -> book().alarm(value, !book().of(value.entry()).alarm()));
    }

    private void write(Watched value, Personal before, Personal now) {
        if (now.equals(before)) return;
        write(() -> {
            Runnable back = book().write(value, now.note(), now.wish(), now.alarm());
            boolean noted = !before.note().isEmpty() && now.note().isEmpty(), wished = before.wish() != null && now.wish() == null;
            if (noted || wished) offerBack(value, noted && wished ? "Notiz und Wunschkurs gelöscht" : noted ? "Notiz gelöscht" : "Wunschkurs gelöscht", back);
        });
    }

    private void write(Runnable task) {
        writing = writing.thenRunAsync(() -> {
            try {
                task.run();
            } catch (RuntimeException failure) {
                Platform.runLater(() -> notice.accept(Objects.requireNonNullElse(failure.getMessage(), "Die Notiz ließ sich nicht speichern.")));
            }
        }, context.worker());
    }

    private void offerBack(Watched value, String gone, Runnable back) {
        context.research().find(NoticeCenter.class).ifPresent(cards -> cards.mention(new Notice("watch-note-" + value.key(), Notice.Kind.INFO, gone,
                value.entry().instrumentName(), value.instrument(), desk.now().toInstant(), null)
                .offering(Notice.Action.of("Rückgängig", () -> Platform.runLater(() -> write(back)))), false));
    }
}
