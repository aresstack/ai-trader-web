package demo.ui.fx.present;

import com.aresstack.aitrader.analysis.drawing.AttributePrompt;
import com.aresstack.aitrader.analysis.drawing.ChanceRiskTool;
import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;
import com.aresstack.aitrader.analysis.drawing.LineDash;
import com.aresstack.aitrader.analysis.indicator.IndicatorParameter;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.chart.DrawingLayer;
import demo.ui.fx.chart.GlowLayer;
import demo.ui.fx.chart.PatternLayer;
import demo.ui.fx.panel.WorkspacePanel;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * What an advisor does inside a chart beyond pointing: draw with the user's drawing tools, show and hide
 * indicators, and let all patterns of a kind glow. These are the gestures of someone explaining at a chart, so
 * they need no question. Deleting is the exception: an advisor removes its own drawings freely, the user's
 * only as {@link AdvisorRights} says.
 */
final class ChartTools {
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
    private static final DateTimeFormatter SECOND = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final List<DateTimeFormatter> TIMES = List.of(DateTimeFormatter.ISO_LOCAL_DATE_TIME,
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm[:ss]"), DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm[:ss]"));
    private static final List<DateTimeFormatter> DAYS = List.of(DAY, DateTimeFormatter.ofPattern("dd.MM.yyyy"));
    private static final int MOST_CANDLES = 300;

    private final Stagehand windows;

    private ChartTools(Stagehand windows) {
        this.windows = windows;
    }

    static void register(DeskToolbox toolbox, Stagehand windows) {
        ChartTools tools = new ChartTools(windows);
        ChartCompare compare = new ChartCompare(windows, tools::chart);
        toolbox.topic(ToolTopic.of("chart", "work inside a chart: read its candles, draw lines, arrows and text, show or hide indicators, put an "
                        + "index or another share beside it in percent, let patterns glow",
                "Im Chart erklärst du am Bild: chart_read nennt Kerzen, Indikatoren, Zeichnungen und Zeichenwerkzeuge, "
                        + "chart_draw zeichnet (Trendlinie, waagerechte Linie, Pfeil, Text; mit chance-risk einen Kauf mit Einstieg, "
                        + "Stopp und Ziel, dessen Karte Stückzahl, Risiko und Chance in Euro nennt), chart_indicator blendet einen Indikator "
                        + "ein oder aus, chart_compare stellt den Index, die Branche oder eine andere Aktie in Prozent daneben und sagt, "
                        + "wer besser lief, und chart_highlight lässt alle Muster einer Art in einer Neonfarbe leuchten, etwa alle "
                        + "Kopf-Schulter-Formationen; nenne dem Nutzer die Farbe (die türkisen). Nimm mit chart_highlight_end und "
                        + "chart_erase wieder weg, was du nicht mehr brauchst, bevor du etwas anderes erklärst. Zeichnungen des "
                        + "Nutzers löschst du nur, wenn er es verlangt.",
                "chart", "kerze", "candle", "indikator", "rsi", "macd", "bollinger", "stochastik", "durchschnitt", "gleitend", "pivot",
                "trend", "unterstützung", "widerstand", "muster", "formation", "doji", "hammer", "kopf schulter", "dreieck",
                "fibonacci", "zeichne", "zeichnung", "blende", "einblend", "ausblend", "volumen", "zoom", "kursverlauf", "chance", "risiko", "stückzahl", "einstieg", "stopp", "kursziel",
                "im vergleich zu", "vergleich mit", "verglichen mit", "besser als der", "schlechter als der", "stärker als der", "schwächer als der",
                "als der markt", "als der index", "mit dem index", "gegen den index"));
        DeskTool.Parameter panel = new DeskTool.Parameter("panel", "Id of the chart window as view_list and view_open give "
                + "it, e.g. chart-3; chart means the one in front.", DeskTool.Kind.TEXT, true);
        toolbox.register(new DeskTool("chart_read",
                        "What you can work with in a chart: its interval and the span of its candles, its indicators and "
                                + "which further ones there are, its drawings with their ids and who made them, the drawing "
                                + "tools, the highlights, and on request the last candles with their prices. Read this before "
                                + "you draw, so your points lie on real times and prices. The recognised patterns are in view_read.",
                        List.of(panel, new DeskTool.Parameter("candles", "List so many of the last candles (time, open, high, "
                                + "low, close). Default 0, at most " + MOST_CANDLES + ".", DeskTool.Kind.NUMBER, false)),
                        arguments -> DeskToolResult.text(tools.read(ViewTools.text(arguments, "panel"), ViewTools.number(arguments, "candles", 0)))))
                .register(new DeskTool("chart_draw",
                        "Draw into a chart with one of its drawing tools, e.g. a trend line through two lows, a horizontal "
                                + "line at a support, an arrow at a candle or a short text. The drawing stays in the chart of "
                                + "this security like one the user made, marked as yours; the user can move, restyle or "
                                + "delete it. Returns its id. Say in half a sentence what you are drawing.",
                        List.of(panel,
                                new DeskTool.Parameter("tool", "Id of the drawing tool as chart_read lists it, e.g. trend-line, "
                                        + "horizontal-line, vertical-line, rectangle, arrow, text, fibonacci-retracement.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("points", "The anchors as 'time price', separated by semicolons, as many as "
                                        + "the tool takes, e.g. '2026-03-02T10:15 101.50; 2026-03-02T14:00 103.20'. Time as "
                                        + "chart_read writes it (a day alone for daily candles), price with a decimal point. A "
                                        + "horizontal line takes a price alone, a vertical line a time alone.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("text", "The words of a text drawing.", DeskTool.Kind.TEXT, false),
                                new DeskTool.Parameter("colour", "Line colour as #rrggbb. Default: the chart's own line colour.", DeskTool.Kind.TEXT, false),
                                new DeskTool.Parameter("dash", "solid, dashed or dotted. Default solid.", DeskTool.Kind.TEXT, false),
                                new DeskTool.Parameter("extend", "Extend the line to the right edge, where the tool can. Default false.",
                                        DeskTool.Kind.FLAG, false)),
                        arguments -> DeskToolResult.text(tools.draw(ViewTools.text(arguments, "panel"), ViewTools.text(arguments, "tool"),
                                ViewTools.text(arguments, "points"), ViewTools.text(arguments, "text"), ViewTools.text(arguments, "colour"),
                                ViewTools.text(arguments, "dash"), ViewTools.flag(arguments, "extend")))))
                .register(new DeskTool("chart_erase",
                        "Delete drawings from a chart. Your own drawings you delete freely, e.g. when your explanation "
                                + "moves on. Drawings the user made are the user's: depending on the user's setting they "
                                + "are refused, or the user is asked first and you get the answer. Delete only what you "
                                + "were asked to or what you drew yourself.",
                        List.of(panel, new DeskTool.Parameter("drawings", "Ids of the drawings as chart_read lists them, separated "
                                + "by commas; or 'eigene' for everything you drew, or 'alle' for every drawing of the chart.",
                                DeskTool.Kind.TEXT, true)),
                        arguments -> DeskToolResult.text(tools.erase(ViewTools.text(arguments, "panel"), ViewTools.text(arguments, "drawings")))))
                .register(new DeskTool("chart_indicator",
                        "Show or hide an indicator in a chart, e.g. show the RSI or a 200-day average while you explain "
                                + "it. Showing adds the indicator when the chart does not have it yet; hiding keeps it "
                                + "configured, so the user brings it back with one click on its box top left.",
                        List.of(panel,
                                new DeskTool.Parameter("indicator", "Id or short name as chart_read lists it, e.g. sma, ema, rsi, "
                                        + "macd, bollinger, volume.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("show", "true shows it, false hides it. Default true.", DeskTool.Kind.FLAG, false),
                                new DeskTool.Parameter("parameters", "Its parameters as key=value, separated by commas, e.g. "
                                        + "period=200. Default: the indicator's own; when hiding: every one of that kind.",
                                        DeskTool.Kind.TEXT, false)),
                        arguments -> DeskToolResult.text(tools.indicator(ViewTools.text(arguments, "panel"), ViewTools.text(arguments, "indicator"),
                                !arguments.containsKey("show") || arguments.get("show") == null || ViewTools.flag(arguments, "show"),
                                ViewTools.text(arguments, "parameters")))))
                .register(new DeskTool("chart_compare",
                        "Put another course beside the one in the chart, in percent since the picture begins, as the chart's own "
                                + "compare button does: the index of the share, its industry, the share behind a warrant, or any "
                                + "security. Tells what each of them moved and which did better, so it answers whether a share "
                                + "beat the market. For another period set the chart's Zeitraum first. At most three at once.",
                        List.of(panel,
                                new DeskTool.Parameter("with", "index (the one the share belongs to), branche (its industry), basiswert (the "
                                        + "share behind a warrant), or a name, WKN or ISIN, e.g. DAX. Left out: only tells what is "
                                        + "beside the chart already.", DeskTool.Kind.TEXT, false),
                                new DeskTool.Parameter("show", "false takes it out of the chart again, all of them when with is left out. "
                                        + "Default true.", DeskTool.Kind.FLAG, false)),
                        arguments -> DeskToolResult.text(compare.compare(ViewTools.text(arguments, "panel"), ViewTools.text(arguments, "with"),
                                !arguments.containsKey("show") || arguments.get("show") == null || ViewTools.flag(arguments, "show")))))
                .register(new DeskTool("chart_highlight",
                        "Let every pattern of one kind glow in a chart at once, e.g. all head and shoulders, so the user "
                                + "sees them at a glance without the prices being covered. Each highlight has its own neon "
                                + "colour, which you are told, so you can speak of the turquoise or the pink ones; several "
                                + "highlights can glow side by side. It works whatever patterns the chart itself shows. "
                                + "Take a highlight away with chart_highlight_end when you move on to something else.",
                        List.of(panel,
                                new DeskTool.Parameter("pattern", "The kind of pattern by its name or id, e.g. Kopf-Schulter, "
                                        + "Doppeltop, hammer, engulfing; or the id of one single pattern from view_read.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("colour", "One of " + String.join(", ", GlowLayer.NEON.keySet()) + ", or "
                                        + "#rrggbb. Default: the next colour no highlight of this chart uses; the first is Türkis.",
                                        DeskTool.Kind.TEXT, false)),
                        arguments -> DeskToolResult.text(tools.highlight(ViewTools.text(arguments, "panel"), ViewTools.text(arguments, "pattern"),
                                ViewTools.text(arguments, "colour")))))
                .register(new DeskTool("chart_highlight_end",
                        "Take highlights out of a chart: one by its id or colour, or all of them when you name none. "
                                + "Do this before you explain something else, so the chart shows only what you talk about.",
                        List.of(panel, new DeskTool.Parameter("highlight", "Id (e.g. h2) or colour (e.g. Türkis) of the highlight. "
                                + "Default: all.", DeskTool.Kind.TEXT, false)),
                        arguments -> DeskToolResult.text(tools.highlightEnd(ViewTools.text(arguments, "panel"), ViewTools.text(arguments, "highlight")))));
    }

    // ── Reading ────────────────────────────────────────────────

    private String read(String panelText, int listed) throws Exception {
        String id = windows.panelId(panelText);
        windows.settle(id);
        return Stagehand.onFx(() -> {
            HistoricalChartView view = chart(id);
            List<Candle> candles = view.chart().candles();
            DateTimeFormatter time = format(view);
            StringBuilder text = new StringBuilder("Chart ").append(id);
            String title = view.titleProperty().getValue();
            if (title != null && !title.isBlank()) text.append(" · ").append(title);
            text.append(" · Intervall ").append(view.chart().period()).append('\n');
            if (candles.isEmpty()) {
                text.append("Der Chart hat noch keine Kerzen.\n");
            } else {
                double high = candles.stream().mapToDouble(candle -> candle.high().doubleValue()).max().orElse(0);
                double low = candles.stream().mapToDouble(candle -> candle.low().doubleValue()).min().orElse(0);
                text.append(candles.size()).append(" Kerzen von ").append(time(time, candles.getFirst().time())).append(" bis ")
                        .append(time(time, candles.getLast().time())).append(" · Tief ").append(price(low)).append(" · Hoch ").append(price(high))
                        .append(" · letzter Schluss ").append(price(candles.getLast().close().doubleValue())).append('\n');
                List<Candle> visible = view.chart().visibleCandles();
                if (!visible.isEmpty() && visible.size() < candles.size()) {
                    text.append("Im Ausschnitt zu sehen: ").append(time(time, visible.getFirst().time())).append(" bis ")
                            .append(time(time, visible.getLast().time())).append('\n');
                }
            }
            text.append("Indikatoren im Chart (chart_indicator):");
            if (view.indicators().isEmpty()) text.append(" keine");
            text.append('\n');
            for (IndicatorSpec spec : view.indicators()) {
                text.append("  ").append(spec.type().id()).append(" · ").append(spec.label()).append(" · ").append(spec.type().label())
                        .append(view.isIndicatorHidden(spec) ? " · ausgeblendet" : " · zu sehen").append('\n');
            }
            for (String beside : view.comparison().describe()) text.append(beside).append(" (chart_compare)\n");
            List<String> offered = new ArrayList<>();
            for (IndicatorType type : IndicatorType.values()) {
                StringBuilder entry = new StringBuilder(type.id()).append(" (").append(type.label());
                for (IndicatorParameter parameter : type.parameters()) {
                    entry.append(", ").append(parameter.key()).append('=').append(number(parameter.defaultValue()));
                }
                offered.add(entry.append(')').toString());
            }
            text.append("Indikatoren zur Wahl: ").append(String.join("; ", offered)).append('\n');
            List<Drawing> drawings = view.drawings().drawings();
            text.append("Zeichnungen (").append(drawings.size()).append("):\n");
            for (Drawing drawing : drawings) {
                DrawingTool tool = view.drawings().tools().find(drawing.tool()).orElse(null);
                text.append("  ").append(drawing.id()).append(" · ").append(tool == null ? drawing.tool() : tool.label())
                        .append(DrawingLayer.byAdvisor(drawing) ? " · von dir" : " · vom Nutzer").append(" · ");
                List<String> anchors = new ArrayList<>();
                for (ChartPoint anchor : drawing.anchors().subList(0, Math.min(4, drawing.anchors().size()))) {
                    anchors.add(time(time, anchor.time()) + " " + price(anchor.price()));
                }
                text.append(String.join("; ", anchors));
                if (drawing.anchors().size() > 4) text.append("; …");
                if (!drawing.attribute("text").isEmpty()) text.append(" · „").append(drawing.attribute("text")).append('“');
                ChanceRiskTool.levels(drawing).ifPresent(levels -> text.append(" · Einstieg ").append(price(levels.entry())).append(", Stopp ")
                        .append(price(levels.stop())).append(", Ziel ").append(price(levels.target())).append(", vor Gebühren ")
                        .append(price(Math.round(levels.chancePerRisk() * 100) / 100.0)).append(" € Chance je Euro Risiko"));
                String card = view.chart().companionWords(drawing);
                if (!card.isEmpty()) text.append(" · ausgewählt, auf der Karte daneben: ").append(card);
                text.append('\n');
            }
            List<String> tools = new ArrayList<>();
            for (DrawingTool tool : view.drawings().tools().all()) {
                StringBuilder entry = new StringBuilder(tool.id()).append(" (").append(tool.label()).append(", ");
                entry.append(tool.anchorCount() == 0 ? "beliebig viele Punkte" : tool.anchorCount() == 1 ? "1 Punkt" : tool.anchorCount() + " Punkte");
                if (!tool.points().isEmpty()) entry.append(": ").append(tool.points());
                if (tool.prompt().isPresent()) entry.append(", mit text");
                if (tool.extendable()) entry.append(", extend möglich");
                tools.add(entry.append(')').toString());
            }
            text.append("Zeichenwerkzeuge (chart_draw): ").append(String.join("; ", tools)).append('\n');
            List<GlowLayer.Highlight> highlights = view.highlights();
            text.append("Hervorhebungen (").append(highlights.size()).append(", chart_highlight):\n");
            for (GlowLayer.Highlight highlight : highlights) {
                text.append("  ").append(highlight.id()).append(" · ").append(highlight.colour()).append(" · ").append(highlight.label())
                        .append(" · ").append(hits(view.chart().glow().matches(highlight).size())).append('\n');
            }
            if (listed > 0 && !candles.isEmpty()) {
                int count = Math.min(Math.min(listed, MOST_CANDLES), candles.size());
                text.append("Die letzten ").append(count).append(" Kerzen (Zeit, Eröffnung, Hoch, Tief, Schluss):\n");
                for (Candle candle : candles.subList(candles.size() - count, candles.size())) {
                    text.append("  ").append(time(time, candle.time())).append(' ').append(price(candle.open().doubleValue())).append(' ')
                            .append(price(candle.high().doubleValue())).append(' ').append(price(candle.low().doubleValue())).append(' ')
                            .append(price(candle.close().doubleValue())).append('\n');
                }
            }
            return text.toString().stripTrailing();
        });
    }

    // ── Drawing ────────────────────────────────────────────────

    private String draw(String panelText, String toolText, String points, String words, String colour, String dash, boolean extend) throws Exception {
        String id = windows.panelId(panelText);
        windows.toFront(id);
        windows.settle(id);
        return Stagehand.onFx(() -> {
            HistoricalChartView view = chart(id);
            List<Candle> candles = view.chart().candles();
            if (candles.isEmpty()) throw new IllegalArgumentException("Der Chart hat noch keine Kerzen; darin lässt sich nichts verankern.");
            DrawingLayer layer = view.drawings();
            DrawingTool tool = layer.tools().all().stream().filter(candidate -> candidate.id().equalsIgnoreCase(toolText.strip())
                            || candidate.label().equalsIgnoreCase(toolText.strip())).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Ein Zeichenwerkzeug „" + toolText + "“ gibt es nicht. Zur Wahl: "
                            + String.join(", ", layer.tools().all().stream().map(DrawingTool::id).toList()) + "."));
            List<ChartPoint> anchors = points(points, candles);
            int wanted = tool.anchorCount();
            if (wanted == 0 ? anchors.size() < 2 : anchors.size() != wanted) {
                throw new IllegalArgumentException(tool.label() + " braucht " + (wanted == 0 ? "mindestens 2 Punkte" : wanted == 1 ? "genau 1 Punkt"
                        : "genau " + wanted + " Punkte") + ", gegeben " + (anchors.size() == 1 ? "ist 1" : "sind " + anchors.size()) + ".");
            }
            DrawingStyle style = DrawingStyle.DEFAULT;
            if (!colour.isBlank()) {
                if (!colour.strip().matches("#[0-9a-fA-F]{6}")) throw new IllegalArgumentException("Die Farbe muss als #rrggbb angegeben sein.");
                style = style.withColour(colour.strip());
            }
            if (!dash.isBlank()) {
                style = style.withDash(switch (dash.strip().toLowerCase(Locale.ROOT)) {
                    case "solid", "durchgezogen" -> LineDash.SOLID;
                    case "dashed", "gestrichelt" -> LineDash.DASHED;
                    case "dotted", "gepunktet" -> LineDash.DOTTED;
                    default -> throw new IllegalArgumentException("dash ist solid, dashed oder dotted.");
                });
            }
            Map<String, String> attributes = new LinkedHashMap<>();
            attributes.put(DrawingLayer.AUTHOR, DrawingLayer.ADVISOR);
            Optional<AttributePrompt> prompt = tool.prompt();
            if (prompt.isPresent()) {
                if (words.isBlank()) throw new IllegalArgumentException(tool.label() + " braucht den Parameter text.");
                attributes.put(prompt.get().key(), words.strip());
            }
            if (extend && tool.extendable()) attributes.put("extend", "right");
            Drawing drawing = new Drawing("b-" + UUID.randomUUID().toString().substring(0, 8), tool.id(), anchors, style, attributes);
            ChartProjection projection = view.chart().projection();
            if (projection != null) {
                // As after the last click of the mouse: the tool settles its last anchor and tidies the drawing.
                if (wanted > 1 && !tool.oneGesture()) {
                    int last = anchors.size() - 1;
                    drawing = tool.moveAnchor(drawing, last, projection.x(anchors.get(last)), projection.y(anchors.get(last)), projection);
                }
                drawing = tool.finish(drawing, projection);
            }
            // A drawn trade is taken in hand, so that the card beside it says what it comes to.
            if (ChanceRiskTool.ID.equals(tool.id())) view.chart().addInHand(drawing);
            else {
                layer.add(drawing);
                view.chart().refresh();
            }
            DateTimeFormatter time = format(view);
            List<Candle> visible = view.chart().visibleCandles();
            boolean outside = !visible.isEmpty() && anchors.stream().allMatch(anchor -> anchor.time().isBefore(visible.getFirst().time())
                    || anchor.time().isAfter(visible.getLast().time()));
            return "Gezeichnet: " + tool.label() + " mit der Id " + drawing.id() + " (" + String.join("; ",
                    drawing.anchors().stream().limit(4).map(anchor -> time(time, anchor.time()) + " " + price(anchor.price())).toList()) + ")."
                    + (outside ? " Sie liegt außerhalb des Ausschnitts, den der Nutzer gerade sieht." : "")
                    + (ChanceRiskTool.ID.equals(tool.id()) ? " Eine Karte daneben nennt Papier, Stückzahl, Risiko und Chance in Euro; chart_read liest sie in einer Sekunde." : "");
        });
    }

    /** Anchors from "time price; time price"; a price alone lies at the newest candle, a time alone at that candle's close. */
    private static List<ChartPoint> points(String text, List<Candle> candles) {
        List<ChartPoint> anchors = new ArrayList<>();
        for (String part : text.split(";")) {
            String point = part.strip();
            if (point.isEmpty()) continue;
            int cut = point.lastIndexOf(' ');
            Double price = cut < 0 ? decimal(point) : decimal(point.substring(cut + 1));
            String when = cut < 0 ? (price == null ? point : "") : price == null ? point : point.substring(0, cut).strip();
            if (price != null && cut >= 0 && instant(when) == null) {
                throw new IllegalArgumentException("Die Zeit „" + when + "“ lese ich nicht. Schreib sie wie 2026-03-02T10:15 oder 2026-03-02.");
            }
            Instant time = when.isEmpty() ? candles.getLast().time() : instant(when);
            if (time == null) throw new IllegalArgumentException("Den Punkt „" + point + "“ lese ich nicht. Schreib ihn als 'Zeit Kurs', "
                    + "z. B. 2026-03-02T10:15 101.50.");
            if (price == null) {
                // The close of the candle the time falls into.
                Candle at = candles.getFirst();
                for (Candle candle : candles) {
                    if (candle.time().isAfter(time)) break;
                    at = candle;
                }
                price = at.close().doubleValue();
            }
            anchors.add(new ChartPoint(time, price));
        }
        if (anchors.isEmpty()) throw new IllegalArgumentException("points fehlt: die Anker als 'Zeit Kurs', mit Semikolon getrennt.");
        return anchors;
    }

    private static Double decimal(String text) {
        String number = text.strip();
        if (number.contains(",") && number.contains(".")) number = number.replace(".", "");
        number = number.replace(',', '.');
        if (!number.matches("-?\\d+(\\.\\d+)?")) return null;
        return Double.valueOf(number);
    }

    private static Instant instant(String text) {
        String when = text.strip();
        try {
            return Instant.parse(when);
        } catch (DateTimeParseException notAnInstant) {
            // A local time then.
        }
        for (DateTimeFormatter format : TIMES) {
            try {
                return LocalDateTime.parse(when, format).atZone(ZoneId.systemDefault()).toInstant();
            } catch (DateTimeParseException next) {
                // Try the next way of writing it.
            }
        }
        for (DateTimeFormatter format : DAYS) {
            try {
                return LocalDate.parse(when, format).atStartOfDay(ZoneId.systemDefault()).toInstant();
            } catch (DateTimeParseException next) {
                // Try the next way of writing it.
            }
        }
        return null;
    }

    // ── Deleting ───────────────────────────────────────────────

    private String erase(String panelText, String which) throws Exception {
        String id = windows.panelId(panelText);
        String wanted = which.strip();
        if (wanted.isEmpty()) throw new IllegalArgumentException("Welche Zeichnungen? drawings fehlt: Ids, 'eigene' oder 'alle'.");
        record Chosen(List<Drawing> own, List<Drawing> users, List<String> unknown, String name) {
        }
        Chosen chosen = Stagehand.onFx(() -> {
            HistoricalChartView view = chart(id);
            List<Drawing> all = view.drawings().drawings();
            List<Drawing> picked = new ArrayList<>();
            List<String> unknown = new ArrayList<>();
            if (wanted.equalsIgnoreCase("alle") || wanted.equalsIgnoreCase("all")) picked.addAll(all);
            else if (wanted.equalsIgnoreCase("eigene") || wanted.equalsIgnoreCase("own")) picked.addAll(all.stream().filter(DrawingLayer::byAdvisor).toList());
            else {
                for (String part : wanted.split("[,;\\s]+")) {
                    if (part.isBlank()) continue;
                    Optional<Drawing> found = all.stream().filter(drawing -> drawing.id().equalsIgnoreCase(part)).findFirst();
                    if (found.isPresent()) picked.add(found.get());
                    else unknown.add(part);
                }
            }
            String title = view.titleProperty().getValue();
            return new Chosen(picked.stream().filter(DrawingLayer::byAdvisor).toList(), picked.stream().filter(drawing -> !DrawingLayer.byAdvisor(drawing)).toList(),
                    unknown, title == null || title.isBlank() ? id : title);
        });
        List<Drawing> remove = new ArrayList<>(chosen.own());
        String users = "";
        if (!chosen.users().isEmpty()) {
            int count = chosen.users().size();
            AdvisorRights.Level level = AdvisorRights.eraseUserDrawings();
            String names = Stagehand.onFx(() -> {
                HistoricalChartView view = chart(id);
                return String.join(", ", chosen.users().stream().limit(6).map(drawing -> view.drawings().tools().find(drawing.tool())
                        .map(DrawingTool::label).orElse(drawing.tool())).toList()) + (count > 6 ? ", …" : "");
            });
            // The question waits for the user, so it is asked off the JavaFX thread.
            boolean allowed = AdvisorRights.allowed(level, "Der Berater möchte im Chart „" + chosen.name() + "“ "
                    + (count == 1 ? "eine deiner Zeichnungen" : count + " deiner Zeichnungen") + " löschen: " + names + ".");
            if (allowed) remove.addAll(chosen.users());
            users = allowed ? "" : switch (level) {
                case NEVER -> " " + plural(count) + " des Nutzers " + (count == 1 ? "bleibt" : "bleiben")
                        + ": Der Nutzer hat eingestellt, dass Berater seine Zeichnungen nicht löschen. Bitte ihn, es selbst zu tun.";
                default -> " " + plural(count) + " des Nutzers " + (count == 1 ? "bleibt" : "bleiben")
                        + ": Der Nutzer wurde gefragt und hat nicht zugestimmt.";
            };
        }
        Set<String> ids = new LinkedHashSet<>(remove.stream().map(Drawing::id).toList());
        int removed = ids.size();
        Stagehand.onFx(() -> {
            HistoricalChartView view = chart(id);
            if (!ids.isEmpty() && view.drawings().remove(ids)) view.chart().refresh();
            return null;
        });
        String unknown = chosen.unknown().isEmpty() ? "" : " Nicht gefunden: " + String.join(", ", chosen.unknown()) + " (chart_read nennt die Ids).";
        if (removed == 0 && users.isEmpty() && unknown.isEmpty()) return "Es gab nichts zu löschen.";
        return (removed == 0 ? "Nichts gelöscht." : "Gelöscht: " + plural(removed) + ".") + users + unknown;
    }

    private static String plural(int count) {
        return count == 1 ? "1 Zeichnung" : count + " Zeichnungen";
    }

    // ── Indicators ─────────────────────────────────────────────

    private String indicator(String panelText, String name, boolean show, String parameters) throws Exception {
        String id = windows.panelId(panelText);
        if (show) windows.toFront(id);
        return Stagehand.onFx(() -> {
            HistoricalChartView view = chart(id);
            String wanted = name.strip();
            IndicatorType type = java.util.Arrays.stream(IndicatorType.values()).filter(candidate -> candidate.id().equalsIgnoreCase(wanted)
                            || candidate.shortName().equalsIgnoreCase(wanted) || candidate.label().equalsIgnoreCase(wanted)).findFirst()
                    .or(() -> java.util.Arrays.stream(IndicatorType.values()).filter(candidate -> wanted.length() > 2
                            && (candidate.label() + " " + candidate.keywords()).toLowerCase(Locale.ROOT).contains(wanted.toLowerCase(Locale.ROOT))).findFirst())
                    .orElseThrow(() -> new IllegalArgumentException("Einen Indikator „" + name + "“ kenne ich nicht. chart_read nennt alle."));
            Map<String, Double> values = new LinkedHashMap<>();
            for (String part : parameters.split("[,;]")) {
                if (part.isBlank()) continue;
                String[] pair = part.split("=", 2);
                Double value = pair.length == 2 ? decimal(pair[1]) : null;
                String key = pair[0].strip();
                if (value == null || type.parameter(key).isEmpty()) {
                    throw new IllegalArgumentException("Den Parameter „" + part.strip() + "“ hat " + type.shortName() + " nicht. Es gibt: "
                            + (type.parameters().isEmpty() ? "keine" : String.join(", ", type.parameters().stream().map(IndicatorParameter::key).toList())) + ".");
                }
                values.put(key, value);
            }
            IndicatorSpec spec = new IndicatorSpec(type, values);
            List<IndicatorSpec> same = view.indicators().stream().filter(candidate -> candidate.type() == type
                    && (values.isEmpty() || candidate.equals(spec))).toList();
            if (show) {
                if (same.isEmpty()) {
                    view.showIndicator(spec);
                    return shown(view, spec, "ist jetzt im Chart");
                }
                boolean any = false;
                for (IndicatorSpec candidate : same) {
                    if (!view.isIndicatorHidden(candidate)) continue;
                    view.showIndicator(candidate);
                    any = true;
                }
                return shown(view, same.get(0), any ? "ist wieder eingeblendet" : "war schon zu sehen");
            }
            if (same.isEmpty()) return type.shortName() + " ist nicht im Chart; es gab nichts auszublenden.";
            for (IndicatorSpec candidate : same) {
                if (!view.isIndicatorHidden(candidate)) view.setIndicatorHidden(candidate, true);
            }
            return String.join(", ", same.stream().map(IndicatorSpec::label).toList()) + (same.size() == 1 ? " ist" : " sind")
                    + " ausgeblendet. Der Nutzer holt " + (same.size() == 1 ? "ihn" : "sie") + " mit einem Klick auf das Kästchen oben links zurück.";
        });
    }

    private static String shown(HistoricalChartView view, IndicatorSpec spec, String what) {
        String text = spec.label() + " (" + spec.type().label() + ") " + what + ".";
        if (spec.type() == IndicatorType.VOLUME && !view.chart().hasVolume()) text += " Dieser Wert hat aber keinen Umsatz, es ist nichts zu sehen.";
        else if (view.chart().lowerCollapsed() && spec.type().placement() != com.aresstack.aitrader.analysis.indicator.IndicatorPlacement.OVERLAY) {
            text += " Der Bereich unter dem Kurs ist beim Nutzer aber zugeklappt; dort wäre er zu sehen.";
        }
        return text;
    }

    // ── Highlights ─────────────────────────────────────────────

    private String highlight(String panelText, String patternText, String colour) throws Exception {
        String id = windows.panelId(panelText);
        String wanted = patternText.strip();
        if (wanted.isEmpty()) throw new IllegalArgumentException("Welches Muster? pattern fehlt, z. B. Kopf-Schulter.");
        windows.toFront(id);
        windows.settle(id);
        var searching = Stagehand.onFx(() -> {
            HistoricalChartView view = chart(id);
            if (view.chart().candles().isEmpty()) throw new IllegalArgumentException("Der Chart hat noch keine Kerzen.");
            // The id of one pattern from view_read is kind:first:last candle.
            Optional<PatternMatch> single = view.chart().patternLayer(wanted);
            if (single.isPresent()) {
                return view.highlight(single.get().kind().label(), Set.of(single.get().kind()), PatternLayer.id(single.get()), colour);
            }
            List<PatternKind> kinds = kinds(wanted);
            String label = kinds.size() == 1 ? kinds.get(0).label() : wanted;
            return view.highlight(label, new LinkedHashSet<>(kinds), null, colour);
        });
        HistoricalChartView.Highlighted done = searching.get(20, TimeUnit.SECONDS);
        return Stagehand.onFx(() -> {
            HistoricalChartView view = chart(id);
            GlowLayer.Highlight highlight = done.highlight();
            List<PatternMatch> matches = done.matches();
            if (matches.isEmpty()) {
                view.endHighlight(highlight.id());
                return "In den Kerzen dieses Charts gibt es kein Muster „" + highlight.label() + "“; es leuchtet nichts. "
                        + "Ein längerer Zeitraum oder ein anderes Intervall (view_set) zeigt vielleicht welche.";
            }
            List<Candle> candles = view.chart().candles();
            DateTimeFormatter time = format(view);
            int first = view.chart().firstVisible();
            int last = first + view.chart().visibleCandles().size() - 1;
            long inView = matches.stream().filter(match -> match.endIndex() >= first && match.startIndex() <= last).count();
            List<String> spans = new ArrayList<>();
            for (PatternMatch match : matches.subList(Math.max(0, matches.size() - 8), matches.size())) {
                if (match.endIndex() >= candles.size()) continue;
                String from = time(time, candles.get(Math.max(0, match.startIndex())).time());
                String to = time(time, candles.get(match.endIndex()).time());
                spans.add((highlight.kinds().size() > 1 ? match.kind().label() + " " : "") + (from.equals(to) ? from : from + " bis " + to));
            }
            return "Hervorhebung " + highlight.id() + " in " + highlight.colour() + ": " + hits(matches.size()) + " für „" + highlight.label() + "“ "
                    + (matches.size() == 1 ? "leuchtet" : "leuchten") + (inView == matches.size() ? "" : ", davon " + inView + " im Ausschnitt, den der Nutzer gerade sieht")
                    + ". " + (matches.size() > spans.size() ? "Die letzten: " : "") + String.join("; ", spans)
                    + ". chart_highlight_end nimmt sie wieder weg.";
        });
    }

    /** The kinds a word names: the one it names exactly, else every kind whose name contains it. */
    private static List<PatternKind> kinds(String wanted) {
        String needle = wanted.toLowerCase(Locale.ROOT).replace("formationen", "").replace("formation", "").strip();
        for (PatternKind kind : PatternKind.values()) {
            if (kind.id().equals(needle) || kind.label().equalsIgnoreCase(needle) || kind.englishName().equalsIgnoreCase(needle)) return List.of(kind);
        }
        List<PatternKind> found = PatternKind.search(needle);
        if (found.isEmpty() && needle.contains(" ")) found = PatternKind.search(needle.replace(' ', '-'));
        if (found.isEmpty() || needle.isEmpty()) {
            throw new IllegalArgumentException("Ein Muster „" + wanted + "“ kenne ich nicht. Es gibt: "
                    + String.join(", ", java.util.Arrays.stream(PatternKind.values()).map(PatternKind::label).toList()) + ".");
        }
        return found;
    }

    private String highlightEnd(String panelText, String which) throws Exception {
        String id = windows.panelId(panelText);
        return Stagehand.onFx(() -> {
            HistoricalChartView view = chart(id);
            String wanted = which.strip();
            if (wanted.isEmpty() || wanted.equalsIgnoreCase("alle") || wanted.equalsIgnoreCase("all")) {
                return view.endHighlight(null) ? "Alle Hervorhebungen sind weg." : "Es leuchtete nichts.";
            }
            String colour = GlowLayer.colour(wanted).map(Map.Entry::getKey).orElse(wanted);
            List<GlowLayer.Highlight> found = view.highlights().stream().filter(highlight -> highlight.id().equalsIgnoreCase(wanted)
                    || highlight.colour().equalsIgnoreCase(colour) || highlight.label().equalsIgnoreCase(wanted)).toList();
            if (found.isEmpty()) {
                throw new IllegalArgumentException("Eine Hervorhebung „" + which + "“ gibt es nicht. Es leuchten: " + (view.highlights().isEmpty() ? "keine"
                        : String.join(", ", view.highlights().stream().map(highlight -> highlight.id() + " (" + highlight.colour() + ", " + highlight.label() + ")").toList())) + ".");
            }
            found.forEach(highlight -> view.endHighlight(highlight.id()));
            return "Weg: " + String.join(", ", found.stream().map(highlight -> highlight.label() + " in " + highlight.colour()).toList()) + ".";
        });
    }

    // ── Helpers ────────────────────────────────────────────────

    private HistoricalChartView chart(String id) {
        WorkspacePanel panel = windows.panel(id);
        if (panel.presentable() instanceof ChartPresentation presentation) return presentation.view();
        throw new IllegalArgumentException("Fenster " + id + " zeigt gerade keinen Chart, in dem ich zeichnen kann. "
                + "view_open mit kind chart öffnet einen.");
    }

    /** Daily and longer candles are named by their day, shorter ones to the minute. */
    private static DateTimeFormatter format(HistoricalChartView view) {
        AggregationPeriod period = view.chart().period();
        if (period == null) return MINUTE;
        // Candles shorter than a minute need their seconds, or several of them would carry the same time.
        return period.length().toHours() >= 20 ? DAY : period.length().toSeconds() < 60 ? SECOND : MINUTE;
    }

    private static String time(DateTimeFormatter format, Instant instant) {
        return format.format(instant.atZone(ZoneId.systemDefault()));
    }

    private static String hits(int count) {
        return count == 1 ? "1 Treffer" : count + " Treffer";
    }

    private static String price(double value) {
        return number(Math.round(value * 10000) / 10000.0);
    }

    private static String number(double value) {
        return value == Math.rint(value) && Math.abs(value) < 1e12 ? String.valueOf((long) value)
                : java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}
