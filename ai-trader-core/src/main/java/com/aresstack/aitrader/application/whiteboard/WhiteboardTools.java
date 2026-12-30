package com.aresstack.aitrader.application.whiteboard;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The tools an advisor draws with. The whiteboard takes SVG, so a model needs nothing but the words it already
 * knows; what it sends is read as foreign data ({@link SvgReader}). Drawing opens the window by itself.
 */
public final class WhiteboardTools {
    private WhiteboardTools() {
    }

    /** @param show brings the whiteboard's window on screen; called before anything is drawn */
    public static void register(DeskToolbox toolbox, Whiteboard board, Runnable show) {
        toolbox.topic(ToolTopic.of("whiteboard", "draw a diagram, a sketch or a comparison on the whiteboard when a picture says more than words",
                "Mit whiteboard_draw zeichnest du ein Schaubild auf das Whiteboard, wenn ein Bild mehr sagt als Worte "
                        + "oder eine Tabelle (Gegenüberstellung, Ablauf, Zusammenhang); sag dann in einem Halbsatz, dass du es "
                        + "aufzeichnest. Auf dem Whiteboard zeichnet auch der Nutzer; whiteboard_read zeigt dir, was dort steht.",
                "whiteboard", "tafel", "schaubild", "skizz", "zeichne", "zeichnung", "aufmalen", "male mir", "mal mir", "diagramm", "grafik",
                "stell dar", "bildlich", "zusammenhang"));
        toolbox.register(new DeskTool("whiteboard_draw",
                        "Draw on the whiteboard, a window the user sees next to the conversation: a diagram, a sketch, a table "
                                + "turned into a picture, like a slide. The window opens by itself. Give SVG. The sheet is "
                                + (int) Whiteboard.WIDTH + " x " + (int) Whiteboard.HEIGHT + " units (16:9); either send bare elements in "
                                + "these units, or a whole <svg viewBox=...>, which is fitted into the sheet. Allowed elements: rect, "
                                + "circle, ellipse, line, polyline, polygon, path, text (tspan with x and dy for further lines) and g "
                                + "with transform. Not read: images, scripts, style sheets, gradients, markers in defs, links. "
                                + "marker-end=\"arrow\" on a line, polyline or path draws an arrow head. Leave fill and stroke out, or "
                                + "write currentColor, for the sheet's own ink, which is readable in the light and the dark theme; "
                                + "text on a box you filled yourself needs a colour that fits that fill. Text does not wrap: keep "
                                + "lines short and font-size at 22 or more. Give elements an id if you may change them later: an "
                                + "element with the id of one you drew replaces it where it lies. What the user drew you cannot "
                                + "change. Use only figures and statements you have; a drawing invents nothing.",
                        List.of(new DeskTool.Parameter("svg", "The SVG: bare elements or a whole document.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("clear", "Remove what you drew before first, for a fresh picture. What the user "
                                        + "drew stays. Default false.", DeskTool.Kind.FLAG, false)),
                        arguments -> DeskToolResult.text(draw(board, show, text(arguments, "svg"), flag(arguments, "clear")))))
                .register(DeskTool.of("whiteboard_read",
                        "What is on the whiteboard right now, as SVG. Every element has its id and says in data-author whether "
                                + "the user or an advisor drew it. Read before you add to a drawing or answer a question about it.",
                        arguments -> DeskToolResult.text(read(board))))
                .register(new DeskTool("whiteboard_erase",
                        "Remove elements you drew from the whiteboard. What the user drew stays.",
                        List.of(new DeskTool.Parameter("ids", "The ids, separated by commas or blanks, or all for everything you drew.",
                                DeskTool.Kind.TEXT, true)),
                        arguments -> DeskToolResult.text(erase(board, text(arguments, "ids")))));
    }

    /** Puts an advisor's SVG on the board and says in words what became of it. */
    public static String draw(Whiteboard board, Runnable show, String svg, boolean clear) {
        SvgReader.Drawing drawing = SvgReader.read(svg, BoardElement.Author.ADVISOR, false).fitted(Whiteboard.WIDTH, Whiteboard.HEIGHT);
        String left = drawing.left().isEmpty() ? "" : " Nicht übernommen: " + String.join(", ", drawing.left()) + ".";
        if (drawing.elements().isEmpty()) {
            throw new IllegalArgumentException("Darin ist nichts, was das Whiteboard zeichnen kann." + left
                    + " Erlaubt sind rect, circle, ellipse, line, polyline, polygon, path und text.");
        }
        show.run();
        int cleared = clear ? board.clear(BoardElement.Author.ADVISOR) : 0;
        List<BoardElement> placed = board.draw(drawing.elements(), BoardElement.Author.ADVISOR);
        List<String> ids = placed.stream().map(BoardElement::id).toList();
        String named = ids.size() <= 40 ? String.join(", ", ids) : String.join(", ", ids.subList(0, 40)) + ", …";
        return "Gezeichnet: " + placed.size() + (placed.size() == 1 ? " Element" : " Elemente") + " (" + named + ")."
                + (cleared > 0 ? " Vorher " + cleared + " eigene entfernt." : "") + left + " Das Whiteboard ist zu sehen.";
    }

    private static String read(Whiteboard board) {
        List<BoardElement> elements = board.elements();
        if (elements.isEmpty()) return "Das Whiteboard ist leer. Die Fläche misst " + (int) Whiteboard.WIDTH + " x " + (int) Whiteboard.HEIGHT + ".";
        long own = elements.stream().filter(element -> element.author() == BoardElement.Author.ADVISOR).count();
        return elements.size() + " Elemente, davon " + own + " von Beratern und " + (elements.size() - own) + " vom Nutzer:\n"
                + board.svg(true);
    }

    private static String erase(Whiteboard board, String ids) {
        String wanted = ids.strip();
        if (wanted.isEmpty()) throw new IllegalArgumentException("Welche Elemente? ids fehlt; all nimmt alles, was du gezeichnet hast.");
        if (List.of("all", "alle", "alles", "*").contains(wanted.toLowerCase(Locale.ROOT))) {
            return "Entfernt: " + board.clear(BoardElement.Author.ADVISOR) + " Elemente. Was der Nutzer gezeichnet hat, steht noch.";
        }
        List<String> list = new ArrayList<>(List.of(wanted.split("[\\s,;]+")));
        int gone = board.erase(list, BoardElement.Author.ADVISOR);
        return "Entfernt: " + gone + " von " + list.size() + "."
                + (gone < list.size() ? " Der Rest ist nicht da oder vom Nutzer gezeichnet." : "");
    }

    private static String text(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? "" : String.valueOf(value);
    }

    private static boolean flag(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value instanceof Boolean flag ? flag : value != null && List.of("true", "ja", "1", "an").contains(value.toString().toLowerCase(Locale.ROOT));
    }
}
