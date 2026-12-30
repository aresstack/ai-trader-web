package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.pullback.CauseSources;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import com.aresstack.aitrader.application.sources.DataSource;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.setup.access.AccessHint;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Why the price fell: every reason with who reported it and when, one click away from the report itself. Without
 * evidence it says that no reason was found, and which reports there were at that time.
 */
final class CauseBox extends VBox {
    /** Reports shown for one reason; further ones say the same again. */
    private static final int PER_CAUSE = 2;
    private static final int CAUSES = 3;
    /** Providers of reports the user has to set up, the one with the most reports first. */
    private static final List<DataSource> SET_UP = List.of(SourceCatalog.FINNHUB, SourceCatalog.MARKETAUX);

    /** Opens reports. */
    interface Reader {
        /** The text of a report the program itself can show; told on the JavaFX thread. */
        void text(CauseReport report, Consumer<String> told);

        /** Opens the page of a report in the browser. */
        void browse(String url);

        /** Looks for the reasons once more: a source that was silent answers now. */
        void again();
    }

    private final ReasonWords words;
    private final Reader reader;
    private final ProgressIndicator busy = new ProgressIndicator();
    private final Label none = PullbackUi.wrapped("");
    private final VBox causes = new VBox(5);
    private final Hyperlink more = new Hyperlink();
    private final VBox others = new VBox(4);
    private final Label silent = PullbackUi.wrapped("", "caption");
    private final VBox access = new VBox();
    private DataSource lacking;
    private CauseFinding shown;
    private List<CauseReport> numbered = List.of();
    private boolean open;
    private boolean slight;

    CauseBox(ReasonWords words, Reader reader) {
        super(4);
        this.words = words;
        this.reader = reader;
        setId("pullback-causes");
        busy.setMinSize(12, 12);
        busy.setPrefSize(12, 12);
        busy.setMaxSize(12, 12);
        HBox head = new HBox(6, PullbackUi.title("Grund"), busy);
        head.setAlignment(Pos.CENTER_LEFT);
        none.setId("pullback-no-cause");
        more.setId("pullback-more-reports");
        more.getStyleClass().add("quiet-link");
        more.setOnAction(event -> {
            more.setVisited(false);
            open = !open;
            fillOthers();
        });
        AdvisorMay.press(more);
        getChildren().addAll(head, none, causes, more, others, silent, access);
    }

    /** The reports behind the reasons in the order of their numbers. */
    List<CauseReport> numbered() {
        return numbered;
    }

    static List<CauseReport> numbered(CauseFinding finding) {
        return finding.causes().stream().limit(CAUSES).flatMap(cause -> cause.reports().stream().limit(PER_CAUSE)).toList();
    }

    void show(Pullback pullback) {
        CauseFinding finding = pullback.finding();
        PullbackUi.show(busy, finding.state() == CauseFinding.State.SEARCHING || finding.state() == CauseFinding.State.OPEN && !pullback.slight() && !pullback.noLoss());
        if (finding.equals(shown) && slight == pullback.slight()) return;
        if (shown == null || !shown.causes().equals(finding.causes())) open = false;
        shown = finding;
        slight = pullback.slight();
        numbered = numbered(finding);
        words.wish(Stream.concat(numbered.stream(), finding.others().stream()).toList());
        reword();
    }

    /** Writes everything anew, e.g. because a headline is known in German now. */
    void reword() {
        if (shown == null) return;
        String gap = switch (shown.state()) {
            case FOUND -> "";
            case SEARCHING -> "Wird in Terminen und Meldungen gesucht …";
            case OPEN -> slight ? "Übliche Schwankung, dafür braucht es keinen Grund." : "";
            case NONE -> slight ? "Übliche Schwankung, dafür braucht es keinen Grund." : "Kein Grund gefunden. Keine Meldung und kein Termin passt zeitlich zum Rückgang.";
        };
        none.setText(gap);
        PullbackUi.show(none, !gap.isEmpty());
        List<Node> lines = new ArrayList<>();
        int number = 1;
        for (PullbackCause cause : shown.causes().stream().limit(CAUSES).toList()) {
            boolean first = lines.isEmpty();
            String text = first && !shown.written().isEmpty() ? shown.written() : words.cause(cause);
            VBox reason = new VBox(1, PullbackUi.wrapped(text, first ? "lead" : "further"));
            for (CauseReport report : cause.reports().stream().limit(PER_CAUSE).toList()) reason.getChildren().add(line(number++, report, !text.contains(words.headline(report))));
            lines.add(reason);
        }
        causes.getChildren().setAll(lines);
        PullbackUi.show(causes, !lines.isEmpty());
        fillOthers();
        boolean missing = shown.state() == CauseFinding.State.NONE && !shown.silent().isEmpty();
        silent.setText(missing ? "Nicht befragt: " + String.join("; ", shown.silent()) : "");
        PullbackUi.show(silent, missing);
        lead(missing ? lacking(shown.silent()).orElse(null) : null);
    }

    /** The first silent source the user can do something about; whether it really waits for him, its access knows. */
    static Optional<DataSource> lacking(List<String> silent) {
        return SET_UP.stream().filter(source -> silent.stream().anyMatch(text -> text.startsWith(source.name() + ":"))).findFirst();
    }

    /** One click to where the source is set up. */
    private void lead(DataSource source) {
        PullbackUi.show(access, source != null);
        if (Objects.equals(lacking, source)) return;
        lacking = source;
        access.getChildren().clear();
        if (source == null) return;
        // Why the source was silent stands above already.
        AccessHint hint = AccessHint.of(source.id(), "").then(reader::again);
        hint.setStyle("-fx-padding: 0;");
        access.getChildren().add(hint);
    }

    private void fillOthers() {
        List<CauseReport> reports = shown == null ? List.of() : shown.others();
        int count = reports.size();
        String name = shown != null && shown.state() == CauseFinding.State.FOUND ? count == 1 ? "1 weitere Meldung" : count + " weitere Meldungen" : count == 1 ? "1 Meldung aus dieser Zeit" : count + " Meldungen aus dieser Zeit";
        more.setText(open ? name + " ausblenden" : name);
        PullbackUi.show(more, count > 0);
        others.getChildren().setAll(open ? reports.stream().map(report -> (Node) line(0, report, true)).toList() : List.of());
        PullbackUi.show(others, open && count > 0);
    }

    /** Who said it and when, as the way to the report, and what it said unless that stands above already. */
    private Node line(int number, CauseReport report, boolean headline) {
        boolean inside = report.id().startsWith(CauseSources.BROKER);
        String source = ReasonWords.source(report);
        VBox texts = new VBox(1);
        HBox.setHgrow(texts, Priority.ALWAYS);
        if (headline) texts.getChildren().add(PullbackUi.wrapped(words.headline(report), "headline"));
        if (inside || !report.url().isEmpty()) {
            Hyperlink link = new Hyperlink(source);
            link.getStyleClass().add("source-link");
            link.setTooltip(PullbackUi.tip((words.headline(report).equals(report.headline()) ? "" : report.headline() + "\n") + (inside ? "Zeigt die Meldung hier" : report.url())));
            link.setOnAction(event -> {
                link.setVisited(false);
                if (inside) unfold(report, texts);
                else reader.browse(report.url());
            });
            if (inside) AdvisorMay.press(link);
            texts.getChildren().add(link);
        } else {
            texts.getChildren().add(PullbackUi.wrapped(source, "caption"));
        }
        if (!report.certain()) texts.getChildren().add(PullbackUi.tip(PullbackUi.wrapped("nur über den Namen der Firma gefunden", "caption"), "Die Meldung nennt die Firma. Ob es wirklich um diese Aktie geht, hat das Programm nicht sicher erkannt."));
        HBox line = number > 0 ? new HBox(6, disc(number), texts) : new HBox(texts);
        line.setAlignment(Pos.TOP_LEFT);
        line.setPadding(new Insets(1, 0, 0, 0));
        return line;
    }

    private static Label disc(int number) {
        Label disc = PullbackUi.whole(String.valueOf(number), "number-disc");
        disc.setMinSize(16, 16);
        disc.setMaxSize(16, 16);
        disc.setAlignment(Pos.CENTER);
        return PullbackUi.tip(disc, "Steht mit dieser Nummer im Chart");
    }

    private void unfold(CauseReport report, VBox below) {
        Node there = below.lookup(".article-text");
        if (there != null) {
            below.getChildren().remove(there);
            return;
        }
        Label text = PullbackUi.wrapped("Wird geladen …", "article-text");
        below.getChildren().add(text);
        reader.text(report, text::setText);
    }

    /** What stands in the tooltip of a number in the chart. */
    String naming(int number) {
        if (number < 1 || number > numbered.size()) return "";
        CauseReport report = numbered.get(number - 1);
        return words.headline(report) + "\n" + report.source() + ", " + PullbackText.time(report);
    }

    /** Points the eye to a report whose number was clicked in the chart. */
    void point(int number) {
        for (Node node : lookupAll(".number-disc")) {
            boolean wanted = node instanceof Label label && label.getText().equals(String.valueOf(number));
            node.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("pointed"), wanted);
        }
    }
}
