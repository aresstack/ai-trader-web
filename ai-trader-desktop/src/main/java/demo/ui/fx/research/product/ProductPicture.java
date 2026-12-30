package demo.ui.fx.research.product;

import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.product.ProductFigures;
import com.aresstack.aitrader.domain.product.ProductFigures.Figure;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductSwitch;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.ui.Ui;

import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The situation of a product as the words and numbers {@link ProductView} shows. Worked out in the background, because
 * the value of some certificates takes a moment; painting it does not.
 *
 * @param sentences what there is to say, the most important first; none when nothing is known
 * @param days      headings of the {@link #rows}: today and what follows
 */
record ProductPicture(ProductSituation situation, String title, String description, List<String> sentences, List<Figure> figures,
                      List<String> days, List<Row> rows) {
    /**
     * What becomes of the product when the underlying moves.
     *
     * @param best the column that brings more, of the last day and the change; -1 when nothing is compared
     */
    record Row(String move, String underlying, List<Figure> values, int best) {
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY);
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("d. MMM", Locale.GERMANY);
    private static final DateTimeFormatter SHORT_DAY_AND_YEAR = DateTimeFormatter.ofPattern("d. MMM yy", Locale.GERMANY);

    /** @param change the change to compare with keeping the product; null for none */
    static ProductPicture of(ProductSituation situation, ProductSwitch change) {
        ProductSwitch compared = change != null && change.comparable() && !situation.outlook().isEmpty() ? change : null;
        List<String> days = new ArrayList<>(situation.outlookDays().stream().map(day -> day(day, situation.today())).toList());
        if (compared != null) days.add("mit Wechsel");
        return new ProductPicture(situation, ProductText.title(situation.link()), ProductText.describe(situation.link()),
                ProductText.sentences(situation).stream().map(ProductPicture::kept).toList(), ProductFigures.of(situation), List.copyOf(days), rows(situation, compared));
    }

    /** What belongs together stays on one line: "90,00 €", "5 %" and "20. März". */
    private static String kept(String sentence) {
        return Ui.unitsKept(sentence).replaceAll("(?<=\\d\\.) (?=\\p{Lu})", "\u00a0");
    }

    // ── What if ─────────────────────────────────────────────────

    private static List<Row> rows(ProductSituation situation, ProductSwitch change) {
        List<Row> rows = new ArrayList<>();
        for (ProductSituation.Outlook row : situation.outlook()) {
            List<Figure> values = new ArrayList<>(row.values().stream().map(value -> ProductFigures.outcome(value, situation)).toList());
            Optional<Money> changed = change == null ? Optional.empty() : change.changed(row.underlying());
            int best = changed.map(value -> values.size() - (row.values().getLast().compareTo(value) >= 0 ? 1 : 0)).orElse(-1);
            if (change != null) values.add(changed.map(value -> changed(value, change, situation)).orElseGet(() -> Figure.of("", "–", "")));
            rows.add(new Row(row.percent() == 0 ? "wie jetzt" : AlertText.signedPercent(row.percent()).replace(",0", ""),
                    AlertText.price(row.underlying().setScale(2, RoundingMode.HALF_UP), situation.underlyingCurrency()), List.copyOf(values), best));
        }
        return List.copyOf(rows);
    }

    /** What there is on the last day of the old product after a change, against what was once paid for the old one. */
    private static Figure changed(Money value, ProductSwitch change, ProductSituation situation) {
        Figure outcome = ProductFigures.outcome(value, situation);
        String day = day(change.day(), situation.today());
        return new Figure("", outcome.text(), "So viel hast du am " + day + ", wenn du jetzt wechselst: " + AlertText.number(change.next().holding().orElseThrow().quantity())
                + " Stück " + ProductText.kind(change.next().link()) + (change.rest().signum() > 0 ? " und " + ProductFigures.money(change.rest()) + " übrig" : "") + ". "
                + outcome.explanation(), outcome.tone(), false);
    }

    /** "heute", "16. März", and with the year when it is another one. */
    static String day(LocalDate day, LocalDate today) {
        return day.equals(today) ? "heute" : (day.getYear() == today.getYear() ? SHORT_DAY : SHORT_DAY_AND_YEAR).format(day);
    }

    /** "19.06.2026". */
    static String date(LocalDate day) {
        return DAY.format(day);
    }
}
