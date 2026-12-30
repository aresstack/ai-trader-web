package demo.ui.fx.chart;

import com.aresstack.aitrader.application.chart.ChartEvents.Event;
import com.aresstack.aitrader.application.chart.ChartEvents.Kind;
import com.aresstack.aitrader.application.chart.ChartEvents.Shown;
import com.aresstack.aitrader.application.chart.EventPlaces;
import com.aresstack.aitrader.application.chart.EventPlaces.Mark;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * What happened to the charted security, as small round marks in a row of their own between the picture and the times
 * below it. A letter tells the kind, a filled mark what usually moves the price or did, a second edge that several events
 * share it. The row is there only while the chart holds at least one event.
 *
 * <p>The marks belong to the picture; what is written about them lies on the layer that follows the mouse.
 */
final class EventLayer {
    /** Height of the row. */
    static final double ROW = 18;
    /** Below this height a chart keeps its room for the prices. */
    private static final double LOWEST = 130;
    private static final double RADIUS = 6.5;
    /** Two marks never stand closer than this. */
    private static final double APART = 2 * RADIUS + 3;
    private static final Font LETTER = Font.font("System", FontWeight.BOLD, 9);
    /** So many events of one mark are written out, the rest is counted. */
    private static final int LISTED = 5;

    private List<Shown> events = List.of();
    private Supplier<BigDecimal> before = () -> null;
    private EventPlaces places;
    private List<Candle> placedFor = List.of();
    private List<Mark> marks = List.of();
    private Mark pointed;
    private String presented;
    private HoverCard card;

    /** @return whether the picture changes */
    boolean setEvents(List<Shown> next) {
        if (events.equals(next)) return false;
        events = List.copyOf(next);
        card = null;
        return true;
    }

    List<Shown> events() {
        return events;
    }

    /** The last price before the first candle of a chart of one day; null inside while it is not known. */
    void setBefore(Supplier<BigDecimal> price) {
        before = price == null ? () -> null : price;
    }

    /** Whether the row takes room: some event has its place in this series. */
    boolean prepare(List<Candle> candles, AggregationPeriod period, VenueHours hours, ZoneId zone, double height) {
        if (events.isEmpty() || candles.isEmpty() || height < LOWEST) {
            marks = List.of();
            return false;
        }
        if (places == null || placedFor != candles) {
            places = EventPlaces.of(candles, period, hours == null ? VenueHours.unknown(zone) : hours, zone);
            placedFor = candles;
            card = null;
        }
        Instant now = Instant.now();
        return events.stream().anyMatch(shown -> places.candleOf(shown.event().at(), now) >= 0);
    }

    /** @param room whether {@link #prepare} found something to show */
    void draw(GraphicsContext graphics, ChartPlot plot, boolean room) {
        String held = pointed == null ? "" : pointed.lead().event().id();
        marks = room ? places.marks(events, before.get(), Instant.now(), (int) Math.ceil(APART / plot.step())) : List.of();
        pointed = held.isEmpty() ? null : marks.stream().filter(mark -> mark.lead().event().id().equals(held)).findFirst().orElse(null);
        if (pointed == null) card = null;
        for (Mark mark : marks) {
            if (seen(mark, plot)) draw(graphics, plot, mark, false);
        }
    }

    private static boolean seen(Mark mark, ChartPlot plot) {
        double x = plot.x(mark.candle());
        return x >= plot.left() - 1 && x <= plot.right() + 1;
    }

    private static double middle(ChartPlot plot) {
        return plot.bottom() + ROW / 2 + 0.5;
    }

    private static void draw(GraphicsContext graphics, ChartPlot plot, Mark mark, boolean lit) {
        double x = plot.x(mark.candle());
        double y = middle(plot);
        Color ink = ink(mark.lead().event().kind(), plot);
        Color ground = plot.colours().background();
        boolean filled = mark.strong() || lit;
        graphics.setLineWidth(1);
        if (mark.events().size() > 1) {
            // A second one behind it: there is more than one event here.
            graphics.setStroke(ink.deriveColor(0, 1, 1, lit ? 1 : 0.8));
            graphics.setFill(ground);
            graphics.fillOval(x - RADIUS + 2.5, y - RADIUS, 2 * RADIUS, 2 * RADIUS);
            graphics.strokeOval(x - RADIUS + 2.5, y - RADIUS, 2 * RADIUS, 2 * RADIUS);
        }
        graphics.setFill(filled ? ink : ground);
        graphics.fillOval(x - RADIUS, y - RADIUS, 2 * RADIUS, 2 * RADIUS);
        graphics.setStroke(filled ? ground : ink);
        if (filled) graphics.strokeOval(x - RADIUS - 0.5, y - RADIUS - 0.5, 2 * RADIUS + 1, 2 * RADIUS + 1);
        else graphics.strokeOval(x - RADIUS + 0.5, y - RADIUS + 0.5, 2 * RADIUS - 1, 2 * RADIUS - 1);
        graphics.setFill(filled ? ground : ink);
        graphics.setFont(LETTER);
        graphics.setTextAlign(TextAlignment.CENTER);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.fillText(mark.lead().event().sign(), x, y);
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BASELINE);
        graphics.setFont(CandleChart.LABEL);
    }

    /** Quiet like the axis; only what the user did himself has the colour of his orders. */
    static Color ink(Kind kind, ChartPlot plot) {
        if (kind == Kind.TRADE) return PriceLineLayer.colour(PriceLines.Kind.ORDER, plot.dark());
        return plot.colours().text().interpolate(plot.colours().background(), 0.22);
    }

    // ── Mouse ───────────────────────────────────────────────────

    /** The mark under the mouse. */
    Optional<Mark> at(double x, double y, ChartPlot plot) {
        if (marks.isEmpty() || Math.abs(y - middle(plot)) > ROW / 2 + 1) return Optional.empty();
        Mark nearest = null;
        double closest = RADIUS + 2.5;
        for (Mark mark : marks) {
            double distance = Math.abs(plot.x(mark.candle()) - x);
            if (distance > closest || !seen(mark, plot)) continue;
            closest = distance;
            nearest = mark;
        }
        return Optional.ofNullable(nearest);
    }

    void pointAt(Mark mark) {
        if (mark != pointed) card = null;
        pointed = mark;
    }

    /** Shows an event as if the mouse were on its mark, until null; the mouse itself goes first. */
    void present(String id) {
        presented = id;
        card = null;
    }

    private Mark presentedMark() {
        if (presented == null) return null;
        return marks.stream().filter(mark -> holds(mark, presented)).findFirst().orElse(null);
    }

    private static boolean holds(Mark mark, String id) {
        return mark.events().stream().anyMatch(shown -> shown.event().id().equals(id));
    }

    Mark pointed() {
        return pointed;
    }

    List<Mark> marks() {
        return marks;
    }

    /** Where the mark of this event lies: left, top, right, bottom; null while the picture does not show it. */
    double[] boxOf(String id, ChartPlot plot) {
        for (Mark mark : marks) {
            if (!seen(mark, plot) || !holds(mark, id)) continue;
            double x = plot.x(mark.candle());
            double y = middle(plot);
            return new double[] {x - RADIUS, y - RADIUS, x + RADIUS, y + RADIUS};
        }
        return null;
    }

    /** The mark pointed at stands out, a line leads to its candle, and beside the mouse it says what happened. */
    void drawHover(GraphicsContext graphics, ChartPlot plot, double mouseX, double mouseY) {
        Mark mark = pointed != null ? pointed : presentedMark();
        if (mark == null || !seen(mark, plot)) return;
        graphics.setStroke(plot.colours().text().deriveColor(0, 1, 1, 0.55));
        graphics.setLineWidth(1);
        graphics.setLineDashes(3, 3);
        double x = ChartPlot.snap(plot.x(mark.candle()));
        graphics.strokeLine(x, plot.top(), x, plot.bottom());
        graphics.setLineDashes((double[]) null);
        draw(graphics, plot, mark, true);
        if (card == null) card = card(mark);
        card.draw(graphics, plot, mark == pointed ? mouseX : x, Math.min(mark == pointed ? mouseY : plot.bottom(), plot.bottom()) - 8);
        graphics.setFont(CandleChart.LABEL);
    }

    /** The box beside the mouse while it tells of a purchase or a sale of the user: left, top, right, bottom; else null. */
    double[] ownBox() {
        Mark mark = pointed != null ? pointed : presentedMark();
        boolean own = mark != null && mark.events().stream().anyMatch(shown -> shown.event().kind() == Kind.TRADE);
        return own && card != null ? card.box() : null;
    }

    /** The lines of the box beside the mouse; empty while there is none. */
    List<String> said() {
        return card == null ? List.of() : card.text();
    }

    private HoverCard card(Mark mark) {
        HoverCard text = new HoverCard();
        if (mark.events().size() == 1) {
            Event event = mark.lead().event();
            text.small(event.when());
            text.heading(event.title());
            text.plain(event.text());
            answer(event).ifPresent(answer -> text.move(answer.text(), answer.percent()));
            return text;
        }
        // The one that gives the mark its letter first, the others as they came.
        List<Shown> listed = new ArrayList<>(List.of(mark.lead()));
        mark.events().stream().filter(shown -> shown != mark.lead()).forEach(listed::add);
        for (Shown shown : listed.subList(0, Math.min(LISTED, listed.size()))) {
            Event event = shown.event();
            text.small(event.when());
            text.heading(event.title());
            // The warrant that was bought; everything else has said enough with its title.
            if (event.kind() == Kind.TRADE) text.plain(event.text());
            if (shown == mark.lead()) answer(event).ifPresent(answer -> text.move(answer.text(), answer.percent()));
            text.gap();
        }
        if (listed.size() > LISTED) text.small(listed.size() - LISTED == 1 ? "und ein weiteres Ereignis" : "und " + (listed.size() - LISTED) + " weitere");
        return text;
    }

    private Optional<EventPlaces.Answer> answer(Event event) {
        if (places == null) return Optional.empty();
        return event.kind() == Kind.TRADE ? places.since(event.at(), Instant.now()) : places.answer(event.at(), before.get(), Instant.now());
    }

    /** Everything the box beside the mouse says about an event, in one line for whoever cannot see it. */
    String describe(Event event) {
        StringBuilder text = new StringBuilder(event.when());
        if (!text.isEmpty()) text.append(": ");
        text.append(event.title());
        if (!event.text().isEmpty()) text.append(" · ").append(event.text());
        answer(event).ifPresent(answer -> text.append(" · ").append("Kurs ").append(answer.text()));
        return text.toString();
    }
}
