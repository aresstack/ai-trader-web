package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.PageCurrency;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.research.history.DailyBar;
import demo.ui.fx.ui.Sparkline;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Companies of the same industry with price, change and valuation; a click shows one of them in this window. */
final class PeersCard extends Card {
    private static final int MOST = 8, SPARK = 30;

    /** One company as it is drawn. */
    private record Line(String isin, String name, String price, String original, Double percent, BigDecimal pe, List<BigDecimal> course) {
    }

    private final Rows rows = new Rows();
    private List<Line> shown = List.of();

    PeersCard(PageActions page) {
        super(BriefingCard.PEERS, page);
        content(rows);
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[]{BriefingFacts.PEERS};
    }

    @Override double usualHeight() {
        return 215;
    }

    @Override Answer fill(StockBriefing briefing) {
        String industry = briefing.facts().value(BriefingFacts.PEERS).map(BriefingFacts.Neighbourhood::industry).orElse("");
        List<Line> lines = briefing.peers().stream().limit(MOST).map(this::line).toList();
        if (lines.isEmpty()) {
            return Answer.none("Keine ähnlichen Werte bekannt", industry.isBlank() ? "Zu dieser Firma ist keine Branche bekannt." : "In der Branche " + industry + " ist kein weiterer Wert bekannt.");
        }
        if (!lines.equals(shown)) {
            shown = lines;
            rows.show(lines);
        }
        return Answer.of(industry, "Firmen aus derselben Branche. Ein Klick zeigt den Wert in diesem Fenster.");
    }

    private Line line(StockBriefing.PeerRow row) {
        List<DailyBar> bars = row.series() == null ? List.of() : row.series().bars();
        List<BigDecimal> course = bars.subList(Math.max(0, bars.size() - SPARK), bars.size()).stream().map(DailyBar::close).toList();
        PageCurrency.Amount price = row.price() == null ? null : page().currency().shown(row.price(), row.currency());
        return new Line(row.isin(), row.name(), price == null ? "–" : price.text(), price == null || !price.converted() ? "" : BriefingText.price(row.price(), row.currency()),
                row.percent(), row.pe(), course);
    }

    /**
     * The companies one below the other in columns. Where there is no room, the least important columns go first: the
     * course, the valuation, then the price; name and change always stay.
     */
    private final class Rows extends Region {
        private static final double ROW = 22, HEAD = 16, GAP = 10, NAME = 96;
        private final List<Node[]> cells = new ArrayList<>();
        private final Label[] heads = {Bits.text("", "column-head"), Bits.text("1 Monat", "column-head"), Bits.text("Kurs", "column-head"),
                Bits.text("KGV", "column-head"), Bits.text("Tag", "column-head")};
        private final double[] widths = new double[5];

        private void show(List<Line> lines) {
            cells.clear();
            getChildren().clear();
            Bits.tip(heads[3], com.aresstack.aitrader.application.fundamentals.CompanyFigure.PE.explanation());
            Bits.tip(heads[4], "Bewegung am letzten Handelstag");
            getChildren().addAll(heads);
            for (Line line : lines) {
                Region ground = new Region();
                Bits.click(ground, () -> page().go(line.isin(), line.name()));
                Bits.tip(ground, line.name() + " in diesem Fenster zeigen" + (line.original().isEmpty() ? "" : "\nKurs an der Heimatbörse: " + line.original()));
                Label name = Bits.text(line.name());
                Sparkline course = new Sparkline();
                course.show(line.course(), null);
                Label price = Bits.whole(line.price(), "figure");
                Label pe = Bits.whole(line.pe() == null ? "–" : BriefingText.number(line.pe(), 0), "figure");
                Label move = Bits.move(line.percent());
                Node[] row = {name, course, price, pe, move, ground};
                for (Node cell : row) if (cell != ground) cell.setMouseTransparent(true);
                cells.add(row);
                getChildren().add(ground);
                getChildren().addAll(name, course, price, pe, move);
            }
            requestLayout();
        }

        @Override protected void layoutChildren() {
            double width = getWidth();
            boolean[] shows = {true, true, true, true, true};
            widths[1] = 62;
            for (int k = 2; k < 5; k++) {
                int column = k;
                widths[k] = Math.max(Math.ceil(heads[k].prefWidth(-1)), cells.stream().mapToDouble(row -> Math.ceil(row[column].prefWidth(-1))).max().orElse(0));
            }
            for (int least : new int[]{1, 3, 2}) {
                if (name(width, shows) >= NAME) break;
                shows[least] = false;
            }
            widths[0] = Math.max(20, name(width, shows));
            double x = 0;
            for (int k = 0; k < 5; k++) {
                heads[k].setVisible(shows[k]);
                for (Node[] row : cells) row[k].setVisible(shows[k]);
                if (!shows[k]) continue;
                boolean right = k >= 2;
                double head = Math.min(widths[k], Math.ceil(heads[k].prefWidth(-1)));
                heads[k].resizeRelocate(snapPositionX(right ? x + widths[k] - head : x), 0, head, HEAD);
                for (int i = 0; i < cells.size(); i++) {
                    Node cell = cells.get(i)[k];
                    double wide = right ? Math.ceil(cell.prefWidth(-1)) : widths[k];
                    double high = k == 1 ? ROW - 6 : Math.ceil(cell.prefHeight(-1));
                    cell.resizeRelocate(snapPositionX(right ? x + widths[k] - wide : x), snapPositionY(HEAD + i * ROW + (ROW - high) / 2), wide, high);
                }
                x += widths[k] + GAP;
            }
            for (int i = 0; i < cells.size(); i++) cells.get(i)[5].resizeRelocate(-4, HEAD + i * ROW, width + 8, ROW);
        }

        /** What is left for the name with these columns. */
        private double name(double width, boolean[] shows) {
            double left = width;
            for (int k = 1; k < 5; k++) if (shows[k]) left -= widths[k] + GAP;
            return left;
        }

        @Override protected double computePrefHeight(double width) {
            return cells.isEmpty() ? 0 : HEAD + cells.size() * ROW;
        }

        @Override protected double computeMinHeight(double width) {
            // A longer list than fits is no reason to make the page longer; the first ones are the closest.
            return cells.isEmpty() ? 0 : HEAD + Math.min(cells.size(), 5) * ROW;
        }

        @Override protected double computeMinWidth(double height) {
            return 120;
        }
    }
}
