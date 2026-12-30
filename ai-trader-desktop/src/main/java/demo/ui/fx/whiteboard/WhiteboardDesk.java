package demo.ui.fx.whiteboard;

import com.aresstack.aitrader.application.advisors.AdvisorModelException;
import com.aresstack.aitrader.application.background.BackgroundRefusal;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.whiteboard.BoardElement;
import com.aresstack.aitrader.application.whiteboard.SvgReader;
import com.aresstack.aitrader.application.whiteboard.TableSketch;
import com.aresstack.aitrader.application.whiteboard.Whiteboard;
import com.aresstack.aitrader.application.whiteboard.WhiteboardTools;

import java.nio.file.Path;
import java.util.List;
import java.util.function.BiFunction;

/**
 * The one whiteboard of the running application: its window shows it, the advisors' tools draw on it, and a
 * table of an advisor's answer is sent to it. Until {@link #install} named a file, the board lives in memory
 * only; previews and tests stay that way.
 */
public final class WhiteboardDesk {
    private static volatile Whiteboard board = new Whiteboard();
    private static volatile Runnable show = () -> { };
    /** Asks a model for a drawing; given a brief and a task, it answers with SVG. Null where no model can be asked. */
    private static volatile BiFunction<String, String, String> artist;

    private WhiteboardDesk() {
    }

    /** Keeps the board in {@code <home>/whiteboard/whiteboard.svg}; call once at start, before a window opens. */
    public static void install(Path home) {
        board = new Whiteboard(home.resolve("whiteboard").resolve("whiteboard.svg"));
    }

    /**
     * Gives the advisors their drawing tools.
     *
     * @param open brings the whiteboard's window on screen; safe to call from any thread
     */
    public static void tools(DeskToolbox toolbox, Runnable open) {
        show = open;
        WhiteboardTools.register(toolbox, board, open);
    }

    public static Whiteboard board() {
        return board;
    }

    /** Brings the whiteboard's window on screen. */
    public static void show() {
        show.run();
    }

    /** Who draws a table: the model chosen for the advisors, or a test's own. */
    public static void artist(BiFunction<String, String, String> drawing) {
        artist = drawing;
    }

    /**
     * Shows a table as a picture on the whiteboard. The window opens at once and says that somebody is drawing;
     * the model is asked only now. Where no model is chosen, or what it sends cannot be drawn, the table is laid
     * out as a slide by the program itself, so there is always a picture and it never says more than the table.
     *
     * @param rows the table, heads first
     */
    public static void sketch(String title, List<List<String>> rows) {
        Whiteboard target = board;
        show.run();
        target.drawing(true);
        Thread thread = new Thread(() -> {
            try {
                String svg = null;
                BiFunction<String, String, String> own = artist;
                if (own != null) {
                    try {
                        svg = own.apply(TableSketch.brief(), TableSketch.request(title, rows));
                    } catch (BackgroundRefusal | AdvisorModelException | IllegalStateException noAnswer) {
                        svg = null;
                    }
                }
                SvgReader.Drawing drawing = null;
                if (svg != null) {
                    try {
                        drawing = SvgReader.read(svg, BoardElement.Author.ADVISOR, false).fitted(Whiteboard.WIDTH, Whiteboard.HEIGHT);
                    } catch (IllegalArgumentException unreadable) {
                        drawing = null;
                    }
                }
                if (drawing == null || drawing.elements().size() < 2) {
                    drawing = SvgReader.read(TableSketch.svg(title, rows), BoardElement.Author.ADVISOR, false);
                }
                target.clear(BoardElement.Author.ADVISOR);
                target.draw(drawing.elements(), BoardElement.Author.ADVISOR);
            } catch (RuntimeException failure) {
                // Nothing drawn; the board stays as it was and stops saying that somebody draws.
            } finally {
                target.drawing(false);
            }
        }, "whiteboard-sketch");
        thread.setDaemon(true);
        thread.start();
    }
}
