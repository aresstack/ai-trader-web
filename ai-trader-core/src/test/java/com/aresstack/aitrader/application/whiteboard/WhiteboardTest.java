package com.aresstack.aitrader.application.whiteboard;

import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WhiteboardTest {
    private static final BoardElement.Author USER = BoardElement.Author.USER, ADVISOR = BoardElement.Author.ADVISOR;

    @Test void onlyPlainShapesComeThroughAndWhatWasLeftOutIsSaid() {
        SvgReader.Drawing drawing = SvgReader.read("""
                Hier ist die Zeichnung:
                ```svg
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 800 450">
                  <script>alert(1)</script>
                  <style>rect { fill: red }</style>
                  <defs><linearGradient id="g"><stop offset="0"/></linearGradient></defs>
                  <image href="https://example.org/a.png" width="10" height="10"/>
                  <foreignObject><div>x</div></foreignObject>
                  <use xlink:href="#a"/>
                  <a href="https://example.org"><rect id="a" x="10" y="10" width="100" height="50" onclick="steal()" fill="url(#g)"/></a>
                  <circle cx="5" cy="5" r="3" style="fill: #ff0000; stroke: url(javascript:x); background: url(http://x)"/>
                </svg>
                ```
                Ich hoffe, das hilft.""", ADVISOR, false);
        assertEquals(List.of("rect", "circle"), drawing.elements().stream().map(BoardElement::tag).toList());
        BoardElement rect = drawing.elements().get(0);
        assertEquals("a", rect.id());
        assertFalse(rect.attributes().containsKey("onclick"));
        assertFalse(rect.attribute("fill").contains("url"), rect.attribute("fill"));
        BoardElement circle = drawing.elements().get(1);
        assertEquals("#ff0000", circle.attribute("fill"));
        assertFalse(circle.attributes().values().stream().anyMatch(value -> value.contains("url") || value.contains("javascript")));
        String left = String.join(", ", drawing.left());
        for (String gone : List.of("script", "image", "foreignobject", "use", "Attribut onclick", "Attribut href")) {
            assertTrue(left.contains(gone), gone + " missing in: " + left);
        }
        assertEquals(800, drawing.width());
    }

    @Test void aDocumentThatReachesOutsideIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> SvgReader.read(
                "<!DOCTYPE svg [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><svg><text x=\"1\" y=\"1\">&x;</text></svg>", ADVISOR, false));
        assertThrows(IllegalArgumentException.class, () -> SvgReader.read("kein Bild", ADVISOR, false));
        assertThrows(IllegalArgumentException.class, () -> SvgReader.read("<svg><rect></svg>", ADVISOR, false));
    }

    @Test void aGroupIsDissolvedAndItsMembersKeepItsLook() {
        SvgReader.Drawing drawing = SvgReader.read("""
                <g transform="translate(100 50)" fill="#123456" opacity="0.5" font-size="24">
                  <g transform="scale(2)"><rect x="1" y="2" width="3" height="4" opacity="0.5"/></g>
                  <text x="0" y="30">Zinsen <tspan x="0" dy="1.2em">sinken &amp; steigen</tspan></text>
                  <line x1="0" y1="0" x2="10" y2="0" marker-end="url(#pfeil)" stroke="currentColor"/>
                </g>""", ADVISOR, false);
        assertEquals(3, drawing.elements().size());
        BoardElement rect = drawing.elements().get(0);
        assertEquals("translate(100 50) scale(2)", rect.attribute("transform"));
        assertEquals("#123456", rect.attribute("fill"));
        assertEquals("0.25", rect.attribute("opacity"));
        BoardElement text = drawing.elements().get(1);
        assertEquals("Zinsen\nsinken & steigen", text.text());
        assertEquals("24", text.attribute("font-size"));
        assertEquals("arrow", drawing.elements().get(2).attribute("marker-end"));
        // Bare elements are already in the sheet's units; a whole document is fitted into the sheet.
        assertEquals(drawing, drawing.fitted(Whiteboard.WIDTH, Whiteboard.HEIGHT));
        SvgReader.Drawing whole = SvgReader.read("<svg viewBox=\"0 0 800 450\"><rect width=\"100%\" height=\"50%\"/></svg>", ADVISOR, false);
        assertEquals("800", whole.elements().get(0).attribute("width"));
        assertEquals("225", whole.elements().get(0).attribute("height"));
        assertEquals("translate(0 0) scale(2.00000)", whole.fitted(1600, 900).elements().get(0).attribute("transform"));
    }

    @Test void anAdvisorChangesItsOwnDrawingAndNeverTheUsers() {
        Whiteboard board = new Whiteboard();
        BoardElement mine = board.draw(SvgReader.read("<rect id=\"kasten\" x=\"1\" y=\"1\" width=\"5\" height=\"5\"/>", USER, false).elements(), USER).get(0);
        assertEquals("kasten", mine.id());
        // The advisor uses the same id: its element gets another name, the user's stays.
        List<BoardElement> drawn = board.draw(SvgReader.read("<rect id=\"kasten\" x=\"9\" y=\"9\" width=\"5\" height=\"5\"/><text id=\"t\" x=\"1\" y=\"1\">alt</text>",
                ADVISOR, false).elements(), ADVISOR);
        assertEquals(3, board.elements().size());
        assertFalse(drawn.get(0).id().equals("kasten"));
        assertEquals("1", board.element("kasten").orElseThrow().attribute("x"));
        // Its own id again replaces in place.
        board.draw(SvgReader.read("<text id=\"t\" x=\"1\" y=\"1\">neu</text>", ADVISOR, false).elements(), ADVISOR);
        assertEquals(3, board.elements().size());
        assertEquals("neu", board.element("t").orElseThrow().text());
        assertEquals("t", board.elements().get(2).id());
        // It cannot erase or wipe what the user drew.
        assertEquals(0, board.erase(List.of("kasten"), ADVISOR));
        assertEquals(2, board.clear(ADVISOR));
        assertEquals(List.of("kasten"), board.elements().stream().map(BoardElement::id).toList());
        // The user undoes the advisor's wipe, and may remove anything.
        board.undo();
        assertEquals(3, board.elements().size());
        board.redo();
        assertEquals(1, board.elements().size());
        board.undo();
        assertEquals(1, board.erase(List.of("t"), USER));
        assertEquals(2, board.elements().size());
    }

    @Test void aMovedElementKeepsItsGeometry() {
        BoardElement element = new BoardElement("a", USER, "rect", Map.of("x", "1", "transform", "rotate(45)"), "");
        BoardElement once = element.moved(10, -5.5);
        assertEquals("translate(10 -5.5) rotate(45)", once.attribute("transform"));
        assertEquals("translate(13 -5.5) rotate(45)", once.moved(3, 0).attribute("transform"));
        assertEquals("1", once.attribute("x"));
    }

    @Test void theBoardIsKeptAsAnSvgFileWithItsAuthors(@TempDir Path home) throws Exception {
        Path file = home.resolve("whiteboard").resolve("whiteboard.svg");
        Whiteboard board = new Whiteboard(file);
        board.draw(SvgReader.read("<text x=\"10\" y=\"20\" font-size=\"30\">Erste <tspan x=\"10\" dy=\"1.2em\">Zweite &lt;Zeile&gt;</tspan></text>", USER, false).elements(), USER);
        board.draw(SvgReader.read("<path id=\"weg\" d=\"M0 0 L10 10\" stroke=\"#ff0000\" marker-end=\"arrow\"/>", ADVISOR, false).elements(), ADVISOR);
        String written = Files.readString(file);
        assertTrue(written.startsWith("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 1600 900\">"), written);
        Whiteboard again = new Whiteboard(file);
        assertEquals(board.elements(), again.elements());
        assertEquals(ADVISOR, again.element("weg").orElseThrow().author());
        // A new element does not take a name the file already uses.
        BoardElement next = again.draw(SvgReader.read("<circle r=\"3\"/>", USER, false).elements(), USER).get(0);
        assertEquals(3, again.elements().stream().map(BoardElement::id).distinct().count());
        assertFalse(next.id().isEmpty());
    }

    @Test void theToolsDrawOpenTheWindowAndSayWhatTheyLeftOut() throws Exception {
        Whiteboard board = new Whiteboard();
        AtomicInteger opened = new AtomicInteger();
        DeskToolbox tools = new DeskToolbox();
        WhiteboardTools.register(tools, board, opened::incrementAndGet);
        board.draw(SvgReader.read("<rect x=\"1\" y=\"1\" width=\"5\" height=\"5\"/>", USER, false).elements(), USER);
        String drawn = call(tools, "whiteboard_draw", Map.of("svg", "<circle id=\"k\" cx=\"5\" cy=\"5\" r=\"3\"/><image href=\"x\"/>"));
        assertTrue(drawn.contains("1 Element (k)"), drawn);
        assertTrue(drawn.contains("1 × image"), drawn);
        assertEquals(1, opened.get());
        String read = call(tools, "whiteboard_read", Map.of());
        assertTrue(read.contains("data-author=\"user\"") && read.contains("id=\"k\" data-author=\"advisor\""), read);
        call(tools, "whiteboard_draw", Map.of("svg", "<circle cx=\"9\" cy=\"9\" r=\"3\"/>", "clear", true));
        assertEquals(2, board.elements().size());
        assertTrue(board.element("k").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> call(tools, "whiteboard_draw", Map.of("svg", "<script>x</script>")));
        assertEquals(2, opened.get(), "nothing to draw opens nothing");
        String erased = call(tools, "whiteboard_erase", Map.of("ids", "all"));
        assertTrue(erased.contains("1 Elemente"), erased);
        assertEquals(USER, board.elements().get(0).author());
    }

    @Test void aTableBecomesASlideThatHoldsEveryWordAndStaysOnTheSheet() {
        List<List<String>> rows = List.of(List.of("Faktor", "Spricht für den DAX", "Spricht dagegen"),
                List.of("Zinsen", "Kredite billiger, Aktien attraktiver", "Inflation kann Zinsen wieder hochtreiben"),
                List.of("Gewinne", "Exportfirmen verdienen im Ausland gut", "Schwache Quartalszahlen drücken schnell"),
                List.of("Energie", "Günstigere Preise entlasten die Industrie", "Neue Krisen verteuern Gas und Öl"),
                List.of("Handel", "Ruhiger Welthandel hilft Exporteuren", "Neue Zölle treffen Auto und Maschinenbau"));
        SvgReader.Drawing drawing = SvgReader.read(TableSketch.svg("Mögliche Treiber (nicht für heute belegt)", rows), ADVISOR, false);
        assertTrue(drawing.left().isEmpty(), drawing.left().toString());
        String words = String.join(" ", drawing.elements().stream().filter(element -> element.tag().equals("text"))
                .map(element -> element.text().replace('\n', ' ')).toList());
        for (List<String> row : rows) {
            for (String cell : row) assertTrue(words.contains(cell), cell + " missing in: " + words);
        }
        for (BoardElement element : drawing.elements()) {
            if (!element.tag().equals("rect")) continue;
            double right = Double.parseDouble(element.attribute("x")) + Double.parseDouble(element.attribute("width"));
            double bottom = Double.parseDouble(element.attribute("y")) + Double.parseDouble(element.attribute("height"));
            assertTrue(right <= Whiteboard.WIDTH && bottom <= Whiteboard.HEIGHT, element.toString());
        }
        String request = TableSketch.request("Treiber", rows);
        assertTrue(request.contains("| Zinsen | Kredite billiger, Aktien attraktiver |") && request.contains("Erfinde nichts dazu"), request);
    }

    private static String call(DeskToolbox tools, String name, Map<String, Object> arguments) throws Exception {
        return ((DeskToolResult.Text) tools.find(name).orElseThrow().handler().call(new HashMap<>(arguments))).text();
    }
}
