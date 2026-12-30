package demo.ui.fx.research.journal;

import com.aresstack.aitrader.domain.journal.JournalText;
import com.aresstack.aitrader.domain.journal.JournalTrade;
import demo.ui.fx.export.ExportActions;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/** The trades, a line each: running ones on top, then the latest. */
final class TradeTable extends TableView<JournalTrade> {
    private final EmptyState nothing = new EmptyState(Icons.BOOK, "");

    TradeTable(Supplier<Instant> now) {
        setId("journal-trades");
        setPlaceholder(nothing);
        TableColumn<JournalTrade, String> name = text("Name", "name", 170, trade -> trade.instrument().label());
        TableColumn<JournalTrade, String> wkn = text("WKN", "wkn", 74, trade -> trade.instrument().wkn());
        TableColumn<JournalTrade, Instant> ended = column("Verkauft", "ended", 84, JournalTrade::ended, (trade, time) -> time == null ? "läuft" : JournalUi.day(time));
        ended.setComparator(Comparator.nullsLast(Comparator.naturalOrder()));
        TableColumn<JournalTrade, Instant> opened = column("Gekauft", "opened", 84, JournalTrade::opened, (trade, time) -> JournalUi.day(time));
        TableColumn<JournalTrade, Double> held = column("Gehalten", "held", 80, trade -> trade.held(now.get()).toMinutes() / 1440.0, (trade, days) -> JournalText.span(days));
        TableColumn<JournalTrade, BigDecimal> result = coloured("Ergebnis", "result", 84, JournalTrade::result, JournalUi::euros);
        TableColumn<JournalTrade, BigDecimal> percent = coloured("Ergebnis %", "percent", 78, JournalTrade::percent, JournalText::percent);
        TableColumn<JournalTrade, BigDecimal> risk = coloured("Je Risiko", "risk", 68, JournalTrade::perRisk, value -> JournalText.decimal(value));
        TableColumn<JournalTrade, String> reason = text("Grund", "reason", 100, trade -> trade.reason() == null ? "" : trade.reason().label());
        TableColumn<JournalTrade, String> end = text("Ende", "end", 110, TradeTable::end);
        TableColumn<JournalTrade, BigDecimal> entry = column("Kauf zu", "entry", 74, JournalTrade::entry, (trade, price) -> JournalUi.price(price, trade.first().currency()));
        TableColumn<JournalTrade, BigDecimal> exit = column("Verkauf zu", "exit", 74, JournalTrade::exit, (trade, price) -> JournalUi.price(price, trade.last().currency()));
        TableColumn<JournalTrade, BigDecimal> pieces = column("Stück", "pieces", 60, JournalTrade::bought, (trade, value) -> JournalUi.pieces(value));
        TableColumn<JournalTrade, BigDecimal> fees = column("Gebühren", "fees", 70, trade -> trade.fees(), (trade, value) -> JournalText.euros(value) + (trade.feesKnown() ? "" : " ?"));
        TableColumn<JournalTrade, String> why = text("Warum", "why", 180, JournalTrade::why);
        TableColumn<JournalTrade, String> lesson = text("Gelernt", "lesson", 180, trade -> trade.note().lesson());
        TableColumn<JournalTrade, String> isin = text("ISIN", "isin", 110, trade -> trade.instrument().isin());
        Confidential.mark(why);
        Confidential.mark(lesson);
        getColumns().addAll(List.of(name, wkn, isin, ended, result, percent, held, reason, end, risk, opened, entry, exit, pieces, fees, why, lesson));
        TableColumns.of(this, "journal-trades").names(name, wkn, isin).always(result).scrolls().fills(name)
                .optional(ended, percent, held, reason, end, risk, opened, entry, exit, pieces, fees, why, lesson)
                .numbers(result, percent, risk, entry, exit, pieces, fees).offAtFirst(wkn, isin, opened, entry, exit, pieces, fees, why, lesson)
                .explain(result, "Gewinn oder Verlust in Euro nach Gebühren. Bei einem laufenden Geschäft nur für die schon verkauften Stücke.")
                .explain(percent, "Das Ergebnis im Verhältnis zu dem, was du bezahlt hast.")
                .explain(risk, "Ergebnis geteilt durch das, was der geplante Stopp gekostet hätte. 2 heißt: doppelt so viel gewonnen, wie du riskiert hast.")
                .explain(held, "Vom ersten Kauf bis zum letzten Verkauf.")
                .explain(reason, "Aus deinem Satz gelesen oder von dir gewählt. Danach wird in „Auswertung“ verglichen.")
                .explain(end, "Wodurch das Geschäft zu Ende ging.")
                .explain(fees, "Gebühren aller Käufe und Verkäufe. Ein Fragezeichen heißt, dass nicht alle bekannt sind.").install();
        setRowFactory(table -> new TableRow<>() {
            @Override protected void updateItem(JournalTrade trade, boolean empty) {
                super.updateItem(trade, empty);
                getStyleClass().remove("running");
                if (!empty && trade != null && !trade.closed()) getStyleClass().add("running");
                JournalUi.tip(this, empty || trade == null ? null : TradeWords.story(trade, now.get()));
            }
        });
    }

    EmptyState nothing() {
        return nothing;
    }

    List<MenuItem> export() {
        return ExportActions.table(this, () -> "Handelstagebuch");
    }

    static String end(JournalTrade trade) {
        if (!trade.closed()) return "";
        return switch (trade.last().kind()) {
            case STOP -> "Stopp";
            case TARGET -> "Ziel erreicht";
            case EXPIRY -> "Fälligkeit";
            case KNOCK_OUT -> "Knock-out";
            default -> trade.stopOutcome() == JournalTrade.StopOutcome.BROKEN ? "unter dem Stopp" : "selbst verkauft";
        };
    }

    private static TableColumn<JournalTrade, String> text(String title, String id, double width, Function<JournalTrade, String> value) {
        return column(title, id, width, value, (trade, text) -> text);
    }

    private interface Words<V> {
        String of(JournalTrade trade, V value);
    }

    private static <V> TableColumn<JournalTrade, V> column(String title, String id, double width, Function<JournalTrade, V> value, Words<V> words) {
        return column(title, id, width, value, words, false);
    }

    private static TableColumn<JournalTrade, BigDecimal> coloured(String title, String id, double width, Function<JournalTrade, BigDecimal> value, Function<BigDecimal, String> words) {
        return column(title, id, width, value, (trade, amount) -> words.apply(amount), true);
    }

    private static <V> TableColumn<JournalTrade, V> column(String title, String id, double width, Function<JournalTrade, V> value, Words<V> words, boolean coloured) {
        TableColumn<JournalTrade, V> column = new TableColumn<>(title);
        column.setId(id);
        column.setPrefWidth(width);
        column.setCellValueFactory(cell -> new SimpleObjectProperty<>(value.apply(cell.getValue())));
        column.setCellFactory(cells -> new TableCell<>() {
            @Override protected void updateItem(V item, boolean empty) {
                super.updateItem(item, empty);
                JournalTrade trade = empty || getTableRow() == null ? null : getTableRow().getItem();
                setText(empty || trade == null ? null : item == null && !(id.equals("ended")) ? "–" : words.of(trade, item));
                if (coloured) JournalUi.colour(this, empty ? null : (Number) item);
            }
        });
        return column;
    }
}
