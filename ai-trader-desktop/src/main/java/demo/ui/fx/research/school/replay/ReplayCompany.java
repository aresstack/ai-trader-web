package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.domain.replay.ReplayReveal;
import com.aresstack.aitrader.domain.replay.ReplaySnapshot;
import javafx.geometry.Orientation;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Which share a case was about: its name with the market it belongs to, below them the days. Where it is narrow a long
 * name takes a second line and the market one of its own.
 */
final class ReplayCompany extends Region {
    private static final double GAP = 8, CLOSE = 2;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY);
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);

    private final Label name = ReplaySide.label("replay-company"), kind = ReplaySide.label("caption"), when = ReplaySide.label("caption");

    ReplayCompany(ReplaySnapshot seen, ReplayReveal reveal) {
        name.setText(reveal.name());
        name.setWrapText(true);
        kind.setText(reveal.invented() ? "erfunden" : reveal.marketName());
        if (reveal.invented()) {
            kind.setTooltip(ReplaySide.tip("Diese Firma gibt es nicht. Echte Verläufe kommen dazu, sobald genug Kurse auf deinem Rechner liegen."));
        }
        LocalDate from = reveal.days().get(seen.first(0)), to = reveal.days().get(reveal.days().size() - 1);
        when.setText((from.getYear() == to.getYear() ? SHORT_DAY : DAY).format(from) + " bis " + DAY.format(to));
        when.setWrapText(true);
        setMinWidth(0);
        getChildren().addAll(name, kind, when);
    }

    /** Whether the market still fits behind the name. */
    private boolean row(double width) {
        return Math.ceil(name.prefWidth(-1)) + GAP + Math.ceil(kind.prefWidth(-1)) <= width;
    }

    /** Where the days begin. */
    private double head(double width) {
        return Math.ceil(name.prefHeight(width)) + (row(width) ? 0 : Math.ceil(kind.prefHeight(-1))) + CLOSE;
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computePrefWidth(double height) {
        return 240;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefHeight(double width) {
        double wide = width < 0 ? 240 : width;
        return head(wide) + Math.ceil(when.prefHeight(wide));
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), high = Math.ceil(name.prefHeight(width)), named = Math.min(width, Math.ceil(name.prefWidth(-1)));
        double wide = Math.min(width, Math.ceil(kind.prefWidth(-1))), low = Math.ceil(kind.prefHeight(-1)), head = head(width);
        name.resizeRelocate(0, 0, named, high);
        if (row(width)) kind.resizeRelocate(named + GAP, snapPositionY(name.getBaselineOffset() - kind.getBaselineOffset()), wide, low);
        else kind.resizeRelocate(0, high, wide, low);
        when.resizeRelocate(0, head, width, Math.ceil(when.prefHeight(width)));
    }
}
