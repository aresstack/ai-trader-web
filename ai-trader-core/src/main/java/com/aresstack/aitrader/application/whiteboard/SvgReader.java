package com.aresstack.aitrader.application.whiteboard;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Reads SVG as what it is here: text from a model, a file or the clipboard, so data from somewhere else. Only
 * plain shapes and text come through, each as its own {@link BoardElement}; groups are dissolved into their
 * members, which take the group's colours and transform with them. Scripts, pictures, links, style sheets,
 * references to anything outside or inside the document and event attributes are left out, and what was left out
 * is reported in words.
 */
public final class SvgReader {
    /** The elements a board holds. */
    public static final Set<String> SHAPES = Set.of("rect", "circle", "ellipse", "line", "polyline", "polygon", "path", "text");
    private static final Set<String> GROUPS = Set.of("svg", "g", "a");
    /** Elements that hold nothing to draw; they are skipped without a word. */
    private static final Set<String> SILENT = Set.of("title", "desc", "metadata", "defs", "style");
    private static final Set<String> GEOMETRY = Set.of("x", "y", "width", "height", "rx", "ry", "cx", "cy", "r", "x1", "y1", "x2", "y2",
            "points", "d");
    /** Presentation attributes; those that SVG hands down from a group to its members are in {@link #INHERITED}. */
    private static final Set<String> PRESENTATION = Set.of("fill", "stroke", "stroke-width", "stroke-dasharray", "stroke-linecap",
            "stroke-linejoin", "opacity", "fill-opacity", "stroke-opacity", "font-size", "font-weight", "font-style", "font-family",
            "text-anchor", "dominant-baseline", "marker-end", "marker-start");
    private static final Set<String> INHERITED = Set.of("fill", "stroke", "stroke-width", "stroke-dasharray", "stroke-linecap",
            "stroke-linejoin", "fill-opacity", "stroke-opacity", "font-size", "font-weight", "font-style", "font-family", "text-anchor",
            "marker-end", "marker-start");
    private static final int MOST_ELEMENTS = 3000;
    private static final int LONGEST_PATH = 200_000;
    private static final int LONGEST_VALUE = 200;
    private static final int LONGEST_TEXT = 2000;
    /** A gradient or pattern cannot be followed; the shape keeps a quiet grey so text on it stays readable. */
    private static final String INSTEAD_OF_REFERENCE = "#8a93a0";

    /**
     * What a piece of SVG holds.
     *
     * @param elements the shapes in drawing order; their ids are the document's own where it gave valid ones,
     *                 otherwise empty, and the board names them
     * @param width    the document's own width in its units, 0 when it named no size (bare elements)
     * @param height   likewise
     * @param left     what was left out, e.g. "2 × image"; empty when everything came through
     */
    public record Drawing(List<BoardElement> elements, double width, double height, double minX, double minY, List<String> left) {
        /**
         * The same drawing fitted into a sheet of the given size and centred, when it brought a size of its own;
         * bare elements are taken as already drawn in the sheet's units.
         */
        public Drawing fitted(double sheetWidth, double sheetHeight) {
            if (width <= 0 || height <= 0) return this;
            double scale = Math.min(sheetWidth / width, sheetHeight / height);
            double dx = (sheetWidth - width * scale) / 2 - minX * scale;
            double dy = (sheetHeight - height * scale) / 2 - minY * scale;
            if (Math.abs(scale - 1) < 1e-6 && Math.abs(dx) < 1e-6 && Math.abs(dy) < 1e-6) return this;
            String fit = "translate(" + BoardElement.number(dx) + " " + BoardElement.number(dy) + ") scale("
                    + String.format(Locale.ROOT, "%.5f", scale) + ")";
            List<BoardElement> placed = new ArrayList<>();
            for (BoardElement element : elements) {
                placed.add(element.with("transform", (fit + " " + element.attribute("transform")).strip()));
            }
            return new Drawing(placed, 0, 0, 0, 0, left);
        }
    }

    private SvgReader() {
    }

    /**
     * @param svg    a whole {@code <svg>} document or just elements; a Markdown code fence around it is taken off
     * @param author whom the elements are credited to, unless the text itself says otherwise in {@code data-author}
     *               and {@code trusted} is set (the board's own file)
     * @throws IllegalArgumentException with words for whoever sent it when the text is not XML at all
     */
    public static Drawing read(String svg, BoardElement.Author author, boolean trusted) {
        String text = svg == null ? "" : svg.strip();
        text = text.replaceFirst("^```[a-zA-Z]*\\s*", "").replaceFirst("\\s*```$", "").strip();
        // Models like to explain before and after; the drawing is what stands between the first and last tag.
        int open = text.indexOf('<');
        int close = text.lastIndexOf('>');
        if (open < 0 || close < open) throw new IllegalArgumentException("Das ist kein SVG: es enthält kein Element.");
        text = text.substring(open, close + 1);
        text = text.replaceFirst("^<\\?xml[^>]*\\?>\\s*", "").replaceFirst("(?is)^<!DOCTYPE[^>]*>\\s*", "");
        boolean whole = text.regionMatches(true, 0, "<svg", 0, 4);
        if (!whole) text = "<svg xmlns=\"http://www.w3.org/2000/svg\">" + text + "</svg>";
        Document document;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setNamespaceAware(true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(null);
            document = builder.parse(new InputSource(new StringReader(text)));
        } catch (Exception failure) {
            String reason = failure.getMessage() == null ? "" : " (" + failure.getMessage().replaceAll("\\s+", " ") + ")";
            throw new IllegalArgumentException("Das SVG lässt sich nicht lesen" + reason
                    + ". Es muss wohlgeformtes XML sein: jedes Element geschlossen, & als &amp; geschrieben.");
        }
        Element root = document.getDocumentElement();
        double width = 0, height = 0, minX = 0, minY = 0;
        if (whole) {
            double[] box = numbers(root.getAttribute("viewBox"));
            if (box.length == 4 && box[2] > 0 && box[3] > 0) {
                minX = box[0];
                minY = box[1];
                width = box[2];
                height = box[3];
            } else {
                width = length(root.getAttribute("width"), 0);
                height = length(root.getAttribute("height"), 0);
            }
        }
        Reading reading = new Reading(author, trusted, width, height);
        reading.walk(root, new LinkedHashMap<>(), "", 1, true);
        List<String> left = new ArrayList<>();
        reading.left.forEach((what, count) -> left.add(count + " × " + what));
        return new Drawing(reading.elements, width, height, minX, minY, left);
    }

    private static final class Reading {
        final List<BoardElement> elements = new ArrayList<>();
        final Map<String, Integer> left = new TreeMap<>();
        final BoardElement.Author author;
        final boolean trusted;
        final double width;
        final double height;

        Reading(BoardElement.Author author, boolean trusted, double width, double height) {
            this.author = author;
            this.trusted = trusted;
            this.width = width;
            this.height = height;
        }

        void walk(Element element, Map<String, String> handedDown, String transform, double opacity, boolean root) {
            String tag = local(element);
            Map<String, String> own = attributes(element);
            if (GROUPS.contains(tag)) {
                Map<String, String> inherited = new LinkedHashMap<>(handedDown);
                own.forEach((name, value) -> {
                    if (INHERITED.contains(name)) inherited.put(name, value);
                });
                // The outermost element's place and size are the sheet's business, see Drawing.fitted.
                String placed = root ? transform : join(transform, own.get("transform"));
                double faded = opacity * fraction(own.get("opacity"));
                for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
                    if (child instanceof Element member) walk(member, inherited, placed, faded, false);
                }
                return;
            }
            if (!SHAPES.contains(tag)) {
                if (!SILENT.contains(tag)) left.merge(tag, 1, Integer::sum);
                return;
            }
            if (elements.size() >= MOST_ELEMENTS) {
                left.merge("Element über der Grenze von " + MOST_ELEMENTS, 1, Integer::sum);
                return;
            }
            Map<String, String> attributes = new LinkedHashMap<>();
            for (String name : GEOMETRY) {
                String value = own.get(name);
                if (value == null) continue;
                // Percentages mean the document's own size; a board element stands for itself.
                if (value.endsWith("%") && !name.equals("d") && !name.equals("points")) {
                    boolean across = Set.of("x", "width", "cx", "x1", "x2", "rx").contains(name);
                    value = BoardElement.number(length(value, across ? width : height));
                }
                attributes.put(name, value);
            }
            handedDown.forEach(attributes::put);
            own.forEach((name, value) -> {
                if (PRESENTATION.contains(name)) attributes.put(name, value);
            });
            double faded = opacity * fraction(own.get("opacity"));
            if (faded < 0.999) attributes.put("opacity", BoardElement.number(faded));
            else attributes.remove("opacity");
            String placed = join(transform, own.get("transform"));
            if (!placed.isEmpty()) attributes.put("transform", placed);
            String text = tag.equals("text") ? lines(element) : "";
            if (tag.equals("text") && text.isBlank()) return;
            String id = element.getAttribute("id").strip();
            if (!id.matches("[A-Za-z][A-Za-z0-9_-]{0,40}")) id = "";
            BoardElement.Author drawnBy = author;
            if (trusted) {
                String says = element.getAttribute("data-author");
                if (says.equals("user")) drawnBy = BoardElement.Author.USER;
                else if (says.equals("advisor")) drawnBy = BoardElement.Author.ADVISOR;
            }
            elements.add(new BoardElement(id, drawnBy, tag, attributes, text));
        }

        /** The attributes that may pass, with the declarations of a {@code style} attribute among them. */
        private Map<String, String> attributes(Element element) {
            Map<String, String> result = new LinkedHashMap<>();
            NamedNodeMap all = element.getAttributes();
            String style = "";
            for (int i = 0; i < all.getLength(); i++) {
                Node attribute = all.item(i);
                String name = attribute.getLocalName() == null ? attribute.getNodeName() : attribute.getLocalName();
                name = name.toLowerCase(Locale.ROOT);
                if (name.equals("style")) {
                    style = attribute.getNodeValue();
                    continue;
                }
                take(result, name, attribute.getNodeValue());
            }
            for (String declaration : style.split(";")) {
                int colon = declaration.indexOf(':');
                if (colon > 0) take(result, declaration.substring(0, colon).strip().toLowerCase(Locale.ROOT), declaration.substring(colon + 1));
            }
            return result;
        }

        private void take(Map<String, String> result, String name, String raw) {
            boolean known = GEOMETRY.contains(name) || PRESENTATION.contains(name) || name.equals("transform");
            if (!known || raw == null) {
                if (name.startsWith("on") || name.equals("href")) left.merge("Attribut " + name, 1, Integer::sum);
                return;
            }
            String value = raw.replaceAll("[\\p{Cntrl}]+", " ").strip();
            if (value.isEmpty()) return;
            String lower = value.toLowerCase(Locale.ROOT);
            if (name.startsWith("marker-")) {
                // Markers live in defs, which are not read; any marker means the one arrow head a board draws.
                if (!lower.equals("none")) result.put(name, "arrow");
                return;
            }
            if (lower.contains("url(") || lower.contains("javascript:") || lower.contains("expression(") || lower.contains("@import")
                    || lower.contains("<") || lower.contains("\\")) {
                if (name.equals("fill") || name.equals("stroke")) {
                    result.put(name, INSTEAD_OF_REFERENCE);
                    left.merge("Verlauf oder Muster (grau gezeichnet)", 1, Integer::sum);
                }
                return;
            }
            boolean longValue = name.equals("d") || name.equals("points");
            if (value.length() > (longValue ? LONGEST_PATH : LONGEST_VALUE)) {
                left.merge("zu langes Attribut " + name, 1, Integer::sum);
                return;
            }
            if (lower.endsWith("px") && !longValue) value = value.substring(0, value.length() - 2).strip();
            result.put(name, value);
        }
    }

    /** The lines of a text element: its own words, and a new line for every tspan that sets x, y or dy. */
    private static String lines(Element text) {
        StringBuilder lines = new StringBuilder();
        collect(text, lines);
        String result = lines.toString().lines().map(line -> line.replaceAll("\\s+", " ").strip())
                .filter(line -> !line.isEmpty()).reduce((a, b) -> a + "\n" + b).orElse("");
        return result.length() > LONGEST_TEXT ? result.substring(0, LONGEST_TEXT) : result;
    }

    private static void collect(Node node, StringBuilder lines) {
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() == Node.TEXT_NODE || child.getNodeType() == Node.CDATA_SECTION_NODE) {
                lines.append(child.getNodeValue().replace('\n', ' '));
            } else if (child instanceof Element element && local(element).equals("tspan")) {
                boolean newLine = element.hasAttribute("x") || element.hasAttribute("dy") || element.hasAttribute("y");
                if (newLine && lines.length() > 0) lines.append('\n');
                collect(element, lines);
            }
        }
    }

    private static String local(Element element) {
        String name = element.getLocalName() == null ? element.getTagName() : element.getLocalName();
        return name.toLowerCase(Locale.ROOT);
    }

    private static String join(String outer, String inner) {
        if (inner == null || inner.isBlank()) return outer;
        return outer.isEmpty() ? inner.strip() : outer + " " + inner.strip();
    }

    private static double fraction(String value) {
        if (value == null || value.isBlank()) return 1;
        try {
            double number = value.endsWith("%") ? Double.parseDouble(value.substring(0, value.length() - 1)) / 100 : Double.parseDouble(value);
            return Math.max(0, Math.min(1, number));
        } catch (NumberFormatException notANumber) {
            return 1;
        }
    }

    /** A length in user units; a percentage of the given whole; 0 when it is not a number. */
    public static double length(String value, double whole) {
        if (value == null) return 0;
        String text = value.strip().toLowerCase(Locale.ROOT);
        try {
            if (text.endsWith("%")) return Double.parseDouble(text.substring(0, text.length() - 1)) / 100 * whole;
            text = text.replaceFirst("(px|pt|em|rem|mm|cm|in)$", "").strip();
            return text.isEmpty() ? 0 : Double.parseDouble(text);
        } catch (NumberFormatException notANumber) {
            return 0;
        }
    }

    /** The numbers of a list such as a viewBox or points; what is not a number ends the list. */
    public static double[] numbers(String list) {
        if (list == null || list.isBlank()) return new double[0];
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?").matcher(list);
        List<Double> found = new ArrayList<>();
        while (matcher.find()) found.add(Double.parseDouble(matcher.group()));
        double[] result = new double[found.size()];
        for (int i = 0; i < result.length; i++) result[i] = found.get(i);
        return result;
    }
}
