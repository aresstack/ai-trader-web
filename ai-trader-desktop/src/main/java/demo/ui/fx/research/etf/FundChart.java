package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.FundCourse;
import com.aresstack.aitrader.analysis.research.etf.FundCourse.Span;
import com.aresstack.aitrader.analysis.research.etf.FundLines;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import demo.ui.fx.research.etf.EtfDesk.Compared;
import demo.ui.fx.research.screener.Change;
import demo.ui.fx.research.screener.PercentPlot;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * The courses of the compared funds in percent since the start of the same period. The day under the mouse is read off for all
 * of them at once. Where a fund is younger than the period, all lines begin with it, and the chart says so.
 */
final class FundChart extends VBox {
    private final PercentPlot plot = new PercentPlot();
    private final ChoiceMenu<Span> span = new ChoiceMenu<>("Zeitraum");
    private final Label note = new Label();
    private final Tooltip noted = new Tooltip();
    private final Reading reading = new Reading();
    private final Pane above = new Pane(reading);
    private final EmptyState empty = new EmptyState(Icons.LINE_CHART, "");
    private List<Compared> funds = List.of();
    private ToIntFunction<String> colours = isin -> 0;
    private FundLines lines = FundLines.NONE;

    FundChart() {
        getStyleClass().add("fund-chart");
        for (Span one : Span.values()) span.add(one, one.label());
        span.setId("etf-span");
        span.setWanted(Span.YEAR);
        note.getStyleClass().add("caption");
        note.setMinWidth(0);
        noted.setWrapText(true);
        noted.setMaxWidth(340);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox head = new HBox(8, note, gap, span);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setMinHeight(Region.USE_PREF_SIZE);
        above.setMouseTransparent(true);
        reading.setVisible(false);
        plot.onPointed(this::read);
        StackPane area = new StackPane(plot, above, empty);
        area.setMinSize(0, 0);
        VBox.setVgrow(area, Priority.ALWAYS);
        getChildren().addAll(head, area);
        setSpacing(2);
        setMinSize(0, 0);
    }

    ChoiceMenu<Span> span() {
        return span;
    }

    /** What stands in the area of the chart while there is nothing to draw. */
    EmptyState empty() {
        return empty;
    }

    PercentPlot plot() {
        return plot;
    }

    FundLines lines() {
        return lines;
    }

    List<Compared> funds() {
        return funds;
    }

    String note() {
        return note.getText();
    }

    /** @param colours which of the four colours a fund has */
    void show(List<Compared> next, ToIntFunction<String> colours) {
        funds = next;
        this.colours = colours;
        draw();
    }

    void draw() {
        List<FundCourse> courses = funds.stream().map(Compared::course).toList();
        lines = FundLines.of(courses, span.value());
        boolean drawn = !lines.isEmpty();
        empty.setVisible(!drawn);
        plot.setVisible(drawn);
        reading.setVisible(false);
        List<PercentPlot.Course> shown = new ArrayList<>();
        // The first one, which is the selected one, lies on top.
        for (int i = funds.size() - 1; i >= 0; i--) {
            if (drawn && !funds.get(i).course().isEmpty()) shown.add(new PercentPlot.Course(style(i), lines.percent()[i]));
        }
        plot.show(List.of(lines.days()), shown, false);
        tell();
    }

    private String style(int fund) {
        return "fund-" + Math.max(0, colours.applyAsInt(funds.get(fund).fund().isin()));
    }

    /** Says what the lines leave out: the time before the youngest fund, and what the funds have paid out. */
    private void tell() {
        String text = "", more = "";
        if (!lines.isEmpty()) {
            boolean paid = funds.stream().anyMatch(one -> one.fund().about().distribution() == Distribution.DISTRIBUTING);
            if (lines.youngest() >= 0) {
                Compared youngest = funds.get(lines.youngest());
                String name = youngest.fund().about().shortName();
                if (youngest.complete()) {
                    text = "seit " + EtfText.day(lines.days()[0]);
                    more = "Länger gibt es den ETF „" + name + "“ noch nicht. Verglichen wird über die Zeit, in der es alle gab.";
                } else {
                    text = "Ältere Kurse werden gelesen …";
                    more = "Es fehlen noch Kurse von „" + name + "“.";
                }
            } else if (paid) {
                text = "ohne Ausschüttungen";
            }
            if (paid) more = (more.isEmpty() ? "" : more + "\n") + "Verglichen werden die Kurse. Was ein ETF an Dividenden ausgezahlt hat, fehlt darin.";
        }
        note.setText(text);
        noted.setText(more);
        note.setTooltip(more.isEmpty() ? null : noted);
    }

    // ── The day under the mouse ─────────────────────────────────

    private void read(int day) {
        boolean on = day >= 0 && !lines.isEmpty();
        reading.setVisible(on);
        if (!on) return;
        reading.show(day);
        reading.applyCss();
        double width = Math.ceil(reading.prefWidth(-1)), height = Math.ceil(reading.prefHeight(width)), x = plot.at(day);
        boolean left = x + 12 + width > above.getWidth();
        reading.resizeRelocate(Math.max(0, left ? x - 12 - width : x + 12), 4, width, height);
    }

    /** All funds on one day, the best one on top. */
    private final class Reading extends VBox {
        private final Label day = new Label();
        private final GridPane values = new GridPane();

        Reading() {
            getStyleClass().add("fund-reading");
            setManaged(false);
            day.getStyleClass().add("caption");
            values.setHgap(6);
            values.setVgap(1);
            getChildren().addAll(day, values);
        }

        void show(int at) {
            day.setText(EtfText.day(lines.days()[at]));
            values.getChildren().clear();
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < funds.size(); i++) if (!Double.isNaN(lines.percent()[i][at])) order.add(i);
            order.sort(Comparator.comparingDouble(i -> -lines.percent()[i][at]));
            int row = 0;
            for (int i : order) {
                Label name = new Label(funds.get(i).fund().about().shortName()), value = new Label(Change.percent(lines.percent()[i][at], 1));
                name.setMaxWidth(230);
                value.getStyleClass().add("fund-value");
                value.setMinWidth(Region.USE_PREF_SIZE);
                GridPane.setHalignment(value, HPos.RIGHT);
                values.addRow(row++, mark(style(i)), name, value);
            }
        }
    }

    /** The short piece of line that stands for a fund wherever it is named. */
    static Node mark(String style) {
        Rectangle mark = new Rectangle(12, 3);
        mark.setArcWidth(3);
        mark.setArcHeight(3);
        mark.getStyleClass().addAll("fund-mark", style);
        return mark;
    }
}
