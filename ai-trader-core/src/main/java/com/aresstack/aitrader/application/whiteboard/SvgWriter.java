package com.aresstack.aitrader.application.whiteboard;

import java.util.List;

/** Writes a board's elements as one SVG document, which {@link SvgReader} reads back unchanged. */
public final class SvgWriter {
    private SvgWriter() {
    }

    /** @param authors whether each element says who drew it, as the board's own file and an advisor need it */
    public static String write(List<BoardElement> elements, double width, double height, boolean authors) {
        StringBuilder svg = new StringBuilder("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ")
                .append(BoardElement.number(width)).append(' ').append(BoardElement.number(height)).append("\">\n");
        for (BoardElement element : elements) {
            svg.append("  <").append(element.tag()).append(" id=\"").append(escape(element.id())).append('"');
            if (authors) svg.append(" data-author=\"").append(element.author().word()).append('"');
            element.attributes().forEach((name, value) -> svg.append(' ').append(name).append("=\"").append(escape(value)).append('"'));
            if (!element.tag().equals("text")) {
                svg.append("/>\n");
                continue;
            }
            svg.append('>');
            List<String> lines = element.text().lines().toList();
            if (lines.size() == 1) {
                svg.append(escape(lines.get(0)));
            } else {
                String x = element.attribute("x").isEmpty() ? "0" : element.attribute("x");
                for (int i = 0; i < lines.size(); i++) {
                    svg.append("<tspan x=\"").append(escape(x)).append("\" dy=\"").append(i == 0 ? "0" : "1.2em").append("\">")
                            .append(escape(lines.get(i))).append("</tspan>");
                }
            }
            svg.append("</text>\n");
        }
        return svg.append("</svg>\n").toString();
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
