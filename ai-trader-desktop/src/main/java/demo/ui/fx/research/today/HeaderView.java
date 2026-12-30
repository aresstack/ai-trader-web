package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayHeader;
import com.aresstack.aitrader.application.today.TodayOverview;
import com.aresstack.aitrader.application.today.TodayText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * The head of the page: the day, what the exchanges do right now, and the markets in one sentence. Without a
 * connection it also says since when the page stands and offers to sign in.
 */
final class HeaderView extends Region {
    private static final double ROW = 5;
    private static final double GAP = 8;

    private final Label date = new Label();
    private final Label market = new Label();
    private final List<Label> sessions = new ArrayList<>();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final Label since = new Label();
    private final Button signIn = new Button("Anmelden");
    private final Label problem = new Label();
    private final Tooltip problemTip = new Tooltip();
    private List<TodayHeader.Statement> stated = List.of();

    HeaderView(Runnable connect) {
        getStyleClass().add("today-header");
        date.getStyleClass().add("date");
        market.getStyleClass().add("market");
        market.setWrapText(true);
        since.getStyleClass().add("stand");
        problem.getStyleClass().add("problem");
        problemTip.setWrapText(true);
        problemTip.setMaxWidth(420);
        busy.setMinSize(14, 14);
        busy.setPrefSize(14, 14);
        busy.setMaxSize(14, 14);
        signIn.getStyleClass().add("sign-in");
        signIn.setTooltip(new Tooltip("Beim Broker anmelden; danach füllen sich die Karten von selbst"));
        signIn.setOnAction(event -> connect.run());
        getChildren().addAll(date, market, busy, since, signIn, problem);
        for (Region part : List.of(busy, since, signIn, problem)) part.setVisible(false);
    }

    /**
     * @param state   of the connection
     * @param message what became of the last attempt to sign in; empty when there is nothing to say
     * @param invited the page offers to sign in at another place already
     */
    void show(TodayOverview.Page page, ConnectionController.State state, String message, boolean invited) {
        date.setText(page.header().date());
        market.setText(page.header().market());
        market.setVisible(!page.header().market().isEmpty());
        sessions(page.header().sessions());
        boolean offline = !page.online();
        boolean trying = state == ConnectionController.State.CONNECTING || state == ConnectionController.State.RECONNECTING;
        String stand = page.at() == null ? "" : "Stand " + TodayText.moment(page.at(), page.moment().today());
        since.setText(switch (state) {
            case CONNECTING -> "Die Anmeldung läuft. Fragt comdirect nach einer photoTAN, gib sie am Handy frei.";
            case RECONNECTING -> "Die Verbindung wird wiederhergestellt" + (stand.isEmpty() ? "" : ", bis dahin " + stand);
            default -> stand;
        });
        since.setVisible(offline && !since.getText().isEmpty());
        busy.setVisible(offline && trying);
        boolean out = offline && state == ConnectionController.State.DISCONNECTED;
        signIn.setVisible(out && !invited);
        boolean failed = out && message != null && !message.isBlank();
        problem.setText(failed ? "Die Anmeldung hat nicht geklappt." : "");
        problemTip.setText(failed ? message : "");
        problem.setTooltip(failed ? problemTip : null);
        problem.setVisible(failed);
        requestLayout();
    }

    private void sessions(List<TodayHeader.Statement> statements) {
        if (statements.equals(stated)) return;
        stated = List.copyOf(statements);
        while (sessions.size() < statements.size()) {
            Label label = new Label();
            label.getStyleClass().add("session");
            label.setGraphic(Icons.of(Icons.CLOCK, 12));
            label.setGraphicTextGap(5);
            Tooltip tip = new Tooltip();
            tip.setWrapText(true);
            tip.setMaxWidth(420);
            label.setTooltip(tip);
            sessions.add(label);
            getChildren().add(label);
        }
        for (int i = 0; i < sessions.size(); i++) {
            Label label = sessions.get(i);
            label.setVisible(i < statements.size());
            if (i >= statements.size()) continue;
            label.setText(statements.get(i).text());
            label.getTooltip().setText(statements.get(i).detail().isBlank() ? statements.get(i).text() : statements.get(i).detail());
        }
    }

    private boolean signing() {
        return !parts().isEmpty();
    }

    /** What tells about the connection right now. */
    private List<Region> parts() {
        return Stream.<Region>of(busy, since, signIn, problem).filter(Region::isVisible).toList();
    }

    @Override protected double computePrefHeight(double width) {
        return arrange(width < 0 ? 1200 : width, false);
    }

    @Override protected void layoutChildren() {
        arrange(getWidth(), true);
    }

    /** Lays everything out, or only measures it, so that both can never differ. */
    private double arrange(double width, boolean place) {
        double tall = Math.ceil(date.prefHeight(-1));
        double wide = Math.ceil(date.prefWidth(-1));
        if (place) date.resizeRelocate(0, 0, Math.min(width, wide), tall);
        List<Label> chips = sessions.stream().filter(Label::isVisible).toList();
        double total = chips.stream().mapToDouble(HeaderView::width).sum() + Math.max(0, chips.size() - 1) * GAP;
        double y = tall;
        if (wide + 3 * GAP + total <= width) {
            double x = width - total;
            for (Label chip : chips) {
                double height = Math.ceil(chip.prefHeight(-1));
                if (place) chip.resizeRelocate(snapPositionX(x), snapPositionY((tall - height) / 2), width(chip), height);
                x += width(chip) + GAP;
            }
        } else {
            y += ROW;
            double x = 0;
            double row = 0;
            for (Label chip : chips) {
                double height = Math.ceil(chip.prefHeight(-1));
                if (x > 0 && x + width(chip) > width) {
                    x = 0;
                    y += row + ROW;
                }
                if (place) chip.resizeRelocate(snapPositionX(x), y, Math.min(width, width(chip)), height);
                x += width(chip) + GAP;
                row = height;
            }
            y += row;
        }
        double beside = signing() ? parts().stream().mapToDouble(HeaderView::width).sum() + (parts().size() - 1) * GAP : 0;
        // Next to a short sentence there is room for it; a row of its own would push cards off the page.
        boolean together = beside > 0 && market.isVisible() && width(market) + 3 * GAP + beside <= width;
        double above = y;
        if (market.isVisible()) {
            double height = Math.ceil(market.prefHeight(width));
            if (place) market.resizeRelocate(0, y + 2, together ? width(market) : width, height);
            y += 2 + height;
        }
        if (beside > 0) {
            double row = Math.max(signIn.isVisible() ? signIn.prefHeight(-1) : 0, Math.ceil(since.prefHeight(-1)));
            double top = together ? above + Math.max(ROW, (2 + y - above - row) / 2) : y + ROW;
            double x = together ? width - beside : 0;
            for (Region part : parts()) {
                double height = Math.ceil(part.prefHeight(-1));
                double each = Math.min(width(part), Math.max(0, width - x));
                if (place) part.resizeRelocate(snapPositionX(x), snapPositionY(top + (row - height) / 2), each, height);
                x += each + GAP;
            }
            y = Math.max(y, top + row);
        }
        return Math.ceil(y);
    }

    private static double width(Region part) {
        return Math.ceil(part.prefWidth(-1));
    }
}
