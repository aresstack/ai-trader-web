package demo.ui.fx.chart;

import com.aresstack.aitrader.application.chart.VenueHours;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Faint bands behind the candles traded before the open or after the close of the home exchange.
 * Only where there are candles: a stretch without prices has no slot on the time axis anyway.
 */
final class HoursLayer {
    /** Candles from {@code from} to {@code to}, both included, lie outside the session. */
    record Band(int from, int to) {
    }

    private VenueHours hours;

    /** @return whether the picture changes */
    boolean setHours(VenueHours next) {
        if (hours == next) return false;
        hours = next;
        return true;
    }

    VenueHours hours() {
        return hours;
    }

    /** "vorbörslich", "nachbörslich" …; empty inside the session, for daily candles and where the session is not known. */
    String label(Instant time, boolean intraday) {
        return hours == null || !intraday ? "" : hours.phase(time).label();
    }

    List<Band> bands(ChartPlot plot) {
        List<Band> bands = new ArrayList<>();
        if (hours == null || !hours.phasesKnown() || !plot.intraday()) return bands;
        int from = -1;
        for (int index = plot.first(); index <= plot.last() + 1; index++) {
            boolean outside = index <= plot.last() && hours.phase(plot.candles().get(index).time()) != VenueHours.Phase.REGULAR;
            if (outside && from < 0) from = index;
            if (!outside && from >= 0) {
                bands.add(new Band(from, index - 1));
                from = -1;
            }
        }
        return bands;
    }

    void draw(GraphicsContext graphics, ChartPlot plot) {
        List<Band> bands = bands(plot);
        if (bands.isEmpty()) return;
        graphics.setFill(plot.dark() ? Color.color(1, 1, 1, 0.045) : Color.color(0, 0, 0, 0.055));
        for (Band band : bands) {
            double left = Math.max(plot.left(), plot.x(band.from()) - plot.step() / 2);
            double right = Math.min(plot.right(), plot.x(band.to()) + plot.step() / 2);
            if (right > left) graphics.fillRect(left, plot.top(), right - left, plot.bottom() - plot.top());
        }
    }
}
