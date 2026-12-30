package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.ReportReactions;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;

/**
 * How the price answered the last reports: one column per report, up or down from the middle line, the oldest
 * at the left. The grey stripe is the move one has to reckon with.
 */
final class ReactionBars extends Region {
    private static final double WIDEST = 18, GAP = 6, HEIGHT = 46, TEXT = 13;
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM yy", Locale.GERMAN);

    private final Region stripe = new Region();
    private final Region zero = new Region();
    private final Label first = new Label();
    private final Label last = new Label();
    private final List<Region> bars = new ArrayList<>();
    private List<Double> moves = List.of();
    private double usual;

    ReactionBars() {
        getStyleClass().add("reaction-bars");
        stripe.getStyleClass().add("stripe");
        zero.getStyleClass().add("zero");
        first.getStyleClass().add("tick");
        last.getStyleClass().add("tick");
        setMinSize(80, HEIGHT + TEXT);
        setPrefSize(160, HEIGHT + TEXT);
    }

    void show(ReportReactions reactions, LocalDate today) {
        bars.clear();
        List<Double> next = new ArrayList<>();
        List<ReportReactions.Reaction> oldestFirst = reactions.reactions().reversed();
        for (ReportReactions.Reaction reaction : oldestFirst) {
            Region bar = new Region();
            bar.getStyleClass().addAll("bar", reaction.percent() >= 0 ? "up" : "down");
            Tooltip.install(bar, new Tooltip(describe(reaction, today)));
            bars.add(bar);
            next.add(reaction.percent());
        }
        moves = next;
        OptionalDouble expected = reactions.usual();
        usual = expected.orElse(0);
        stripe.setVisible(usual > 0);
        first.setText(oldestFirst.isEmpty() ? "" : MONTH.format(oldestFirst.getFirst().release().date()));
        last.setText(oldestFirst.size() < 2 ? "" : MONTH.format(oldestFirst.getLast().release().date()));
        getChildren().setAll(stripe, zero, first, last);
        getChildren().addAll(bars);
        requestLayout();
    }

    static String describe(ReportReactions.Reaction reaction, LocalDate today) {
        ReportReactions.Release release = reaction.release();
        StringBuilder text = new StringBuilder();
        text.append("Bericht vom ").append(BriefingText.day(release.date(), today));
        if (!release.period().isBlank()) text.append(" (").append(release.period()).append(")");
        text.append("\nKurs danach: ").append(BriefingText.signed(reaction.percent()));
        if (reaction.twoDays()) text.append(" an zwei Handelstagen, weil die Uhrzeit des Berichts nicht bekannt ist");
        String surprise = switch (release.surprise()) {
            case BETTER -> "Die Zahlen waren besser als erwartet.";
            case WORSE -> "Die Zahlen waren schlechter als erwartet.";
            case AS_EXPECTED -> "Die Zahlen waren wie erwartet.";
            case UNKNOWN -> "";
        };
        return surprise.isEmpty() ? text.toString() : text + "\n" + surprise;
    }

    @Override protected void layoutChildren() {
        if (moves.isEmpty()) return;
        double width = getWidth();
        double most = Math.max(2, Math.max(usual, moves.stream().mapToDouble(Math::abs).max().orElse(0)));
        double middle = HEIGHT / 2;
        double unit = (middle - 1) / most;
        double slot = Math.min(WIDEST + GAP, (width + GAP) / moves.size());
        double used = slot * moves.size() - GAP;
        for (int i = 0; i < moves.size(); i++) {
            double length = Math.max(2, Math.abs(moves.get(i)) * unit);
            bars.get(i).resizeRelocate(snapPositionX(i * slot), snapPositionY(moves.get(i) < 0 ? middle : middle - length), Math.max(3, snapSizeX(slot - GAP)), snapSizeY(length));
        }
        double band = Math.min(middle, usual * unit);
        stripe.resizeRelocate(0, snapPositionY(middle - band), used, snapSizeY(2 * band));
        zero.resizeRelocate(0, snapPositionY(middle) - 0.5, used, 1);
        first.resizeRelocate(0, HEIGHT + 1, first.prefWidth(-1), TEXT);
        double wide = last.prefWidth(-1);
        double x = Math.max(first.prefWidth(-1) + 6, used - wide);
        last.resizeRelocate(x, HEIGHT + 1, wide, TEXT);
    }
}
