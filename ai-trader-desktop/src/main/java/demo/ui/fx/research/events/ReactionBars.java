package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.events.PastReport;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.scene.shape.Line;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What the price did after each of the last reports, the oldest at the left: upwards green, downwards red, all on
 * one scale, so a quiet share and a jumpy one can be told apart at a glance. The percentages stand at the bars; the
 * day, the figures and the verdict are in the tooltip.
 */
public final class ReactionBars extends Region {
    private static final double LABEL = 14, DATE = 14, WIDEST = 26;

    private record Bar(PastReport report, Region body, Label percent, Label day) {
    }

    private final Line zero = new Line();
    private List<Bar> bars = List.of();

    public ReactionBars() {
        getStyleClass().add("reaction-bars");
        zero.getStyleClass().add("zero");
        zero.setManaged(false);
        setMinHeight(96);
        setPrefHeight(96);
        setMaxHeight(96);
    }

    /** @param reports newest first, as they are known; those without a move are left out */
    public void show(List<PastReport> reports, LocalDate today) {
        List<PastReport> told = new ArrayList<>(reports.stream().filter(report -> report.reaction().isPresent()).toList());
        Collections.reverse(told);
        List<Bar> made = new ArrayList<>();
        List<Node> nodes = new ArrayList<>();
        nodes.add(zero);
        for (PastReport report : told) {
            double move = report.reaction().getAsDouble();
            Region body = new Region();
            body.getStyleClass().addAll("bar", move < 0 ? "down" : "up");
            Label percent = small((move > 0 ? "+" : move < 0 ? "−" : "") + BriefingText.number(Math.abs(move), Math.abs(move) < 10 ? 1 : 0));
            percent.getStyleClass().add(move < 0 ? "price-down" : "price-up");
            Label day = small(BriefingText.number(report.day().getMonthValue(), 0) + "/" + String.format("%02d", report.day().getYear() % 100));
            day.getStyleClass().add("faint");
            Tooltip tip = new Tooltip(tip(report, today));
            tip.setWrapText(true);
            tip.setMaxWidth(340);
            for (Node node : List.of(body, percent, day)) Tooltip.install(node, tip);
            made.add(new Bar(report, body, percent, day));
            nodes.addAll(List.of(body, percent, day));
        }
        bars = made;
        getChildren().setAll(nodes);
        requestLayout();
    }

    private static String tip(PastReport report, LocalDate today) {
        String text = "Bericht vom " + BriefingText.day(report.day(), today) + (report.verdict().isEmpty() ? "" : ": " + report.verdict());
        String sentence = report.sentence();
        return sentence.isEmpty() ? text : text + "\n" + sentence;
    }

    private static Label small(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("bar-label");
        label.setAlignment(Pos.CENTER);
        return label;
    }

    @Override protected double computePrefWidth(double height) {
        return bars.size() * 38;
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected void layoutChildren() {
        if (bars.isEmpty()) return;
        double column = Math.min(52, getWidth() / bars.size()), width = Math.min(WIDEST, column - 8);
        double high = 0, low = 0;
        for (Bar bar : bars) {
            high = Math.max(high, bar.report().reaction().getAsDouble());
            low = Math.min(low, bar.report().reaction().getAsDouble());
        }
        // The percentage stands above a rise and below a fall, so both ends keep room for one.
        double room = getHeight() - DATE - (high > 0 ? LABEL : 0) - (low < 0 ? LABEL : 0);
        double scale = high > low ? room / (high - low) : 0;
        double floor = Math.round((high > 0 ? LABEL : 0) + high * scale) + 0.5;
        zero.setStartX(0);
        zero.setEndX(column * bars.size());
        zero.setStartY(floor);
        zero.setEndY(floor);
        for (int index = 0; index < bars.size(); index++) {
            Bar bar = bars.get(index);
            double move = bar.report().reaction().getAsDouble(), size = Math.max(1, Math.abs(move) * scale), x = index * column;
            double top = move < 0 ? floor : floor - size;
            bar.body().resizeRelocate(Math.round(x + (column - width) / 2), Math.round(top), Math.round(width), Math.round(size));
            bar.percent().resizeRelocate(x, move < 0 ? floor + size : floor - size - LABEL, column, LABEL);
            bar.day().resizeRelocate(x, getHeight() - DATE, column, DATE);
        }
    }
}
