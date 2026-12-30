package demo.ui.fx.world;

import com.aresstack.aitrader.domain.world.WorldCase;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** How much was reported about an event on each of the last days, as small bars: one sees whether it grows or fades. */
final class CourseStrip extends Region {
    static final int DAYS = 30;
    private static final double BAR = 4, GAP = 1, HEIGHT = 26;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d.M.", Locale.GERMANY);

    private final List<Region> bars = new ArrayList<>();
    private final Tooltip tip = new Tooltip();
    private int[] counts = new int[DAYS];
    private LocalDate today = LocalDate.EPOCH;

    CourseStrip() {
        getStyleClass().add("course-strip");
        setPickOnBounds(true);
        for (int day = 0; day < DAYS; day++) {
            Region bar = new Region();
            bar.getStyleClass().add("course-bar");
            bar.setManaged(false);
            bar.setMouseTransparent(true);
            bars.add(bar);
            getChildren().add(bar);
        }
        double width = DAYS * (BAR + GAP) - GAP;
        setMinSize(width, HEIGHT);
        setPrefSize(width, HEIGHT);
        setMaxSize(width, HEIGHT);
        Tooltip.install(this, tip);
        addEventHandler(MouseEvent.MOUSE_MOVED, event -> tip.setText(day((int) (event.getX() / (BAR + GAP)))));
    }

    /** "Mo. 28.12.: 5 Meldungen" for the bar under the pointer. */
    String day(int index) {
        int bar = Math.max(0, Math.min(DAYS - 1, index));
        return DAY.format(today.minusDays(DAYS - 1L - bar)) + ": " + (counts[bar] == 0 ? "keine Meldung" : CaseText.reports(counts[bar]));
    }

    void show(WorldCase worldCase, Instant now, ZoneId zone) {
        LocalDate day = now.atZone(zone).toLocalDate();
        int[] next = new int[DAYS];
        worldCase.reports().forEach(report -> {
            if (report.time() == null) return;
            long back = ChronoUnit.DAYS.between(report.time().atZone(zone).toLocalDate(), day);
            if (back >= 0 && back < DAYS) next[DAYS - 1 - (int) back]++;
        });
        if (day.equals(today) && Arrays.equals(counts, next)) return;
        today = day;
        counts = next;
        tip.setText("Meldungen je Tag in den letzten " + DAYS + " Tagen");
        setAccessibleText("Meldungen je Tag in den letzten " + DAYS + " Tagen, heute zuletzt: " + Arrays.toString(next));
        requestLayout();
    }

    @Override protected void layoutChildren() {
        int most = 1;
        for (int count : counts) most = Math.max(most, count);
        for (int index = 0; index < DAYS; index++) {
            // An empty day keeps a hair line, so the time axis stays visible.
            double height = counts[index] == 0 ? 1 : 4 + Math.round((HEIGHT - 4) * counts[index] / (double) most);
            bars.get(index).resizeRelocate(index * (BAR + GAP), HEIGHT - height, BAR, height);
        }
    }
}
