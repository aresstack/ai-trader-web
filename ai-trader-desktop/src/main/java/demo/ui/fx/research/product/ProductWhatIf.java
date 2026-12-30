package demo.ui.fx.research.product;

import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.product.ProductFigures;
import com.aresstack.aitrader.domain.product.ProductFigures.Figure;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import demo.ui.fx.ui.CompactComboBox;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * "Aktie bei 150 $ am 16. März: Schein bei 1,85 €", to be asked in both directions: a price typed on one side gives
 * the price on the other one for the chosen day.
 */
final class ProductWhatIf extends FlowPane {
    private final Label share = new Label();
    private final TextField underlying = new TextField();
    private final Label shareUnit = new Label();
    private final CompactComboBox<LocalDate> day = new CompactComboBox<>();
    private final Label product = new Label();
    private final TextField price = new TextField();
    private final Label productUnit = new Label();
    private final Label result = new Label();
    private ProductSituation situation;
    private String about = "";
    /** The side the user typed on; the other one follows it. */
    private TextField given = underlying;
    private boolean writing;

    ProductWhatIf() {
        super(6, 4);
        getStyleClass().add("product-what-if");
        setAlignment(Pos.CENTER_LEFT);
        for (TextField field : List.of(underlying, price)) {
            field.setPrefColumnCount(5);
            field.setAlignment(Pos.CENTER_RIGHT);
            field.textProperty().addListener((observable, before, text) -> {
                if (writing) return;
                given = field;
                answer();
            });
        }
        underlying.setId("product-what-if-underlying");
        price.setId("product-what-if-price");
        day.setId("product-what-if-day");
        day.setTooltip(new Tooltip("An welchem Tag?"));
        day.valueProperty().addListener((observable, before, chosen) -> {
            if (!writing) answer();
        });
        getChildren().addAll(together(share, underlying, shareUnit), day, together(product, price, productUnit), result);
    }

    /** What belongs together stays on one line. */
    private static HBox together(Label before, TextField field, Label unit) {
        for (Label label : List.of(before, unit)) label.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(4, before, field, unit);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    void show(ProductSituation next) {
        situation = next;
        String key = next.link().instrument().id();
        share.setText(ProductText.underlying(next.link().subject()).substring(4) + " bei");
        product.setText(ProductText.product(next.link()).substring(4) + " bei");
        shareUnit.setText(AlertText.unit(next.underlyingCurrency()));
        productUnit.setText(AlertText.unit(next.currency()));
        List<LocalDate> days = days(next);
        writing = true;
        try {
            day.setLabel(date -> date.equals(situation.today()) ? "heute" : "am " + ProductPicture.day(date, situation.today()));
            LocalDate wanted = key.equals(about) && days.contains(day.getValue()) ? day.getValue() : days.get(Math.min(2, days.size() - 1));
            if (!day.getItems().equals(days)) day.getItems().setAll(days);
            day.setValue(wanted);
            if (!key.equals(about)) {
                about = key;
                given = underlying;
                underlying.setText(next.underlying().map(ProductFigures::underlying).orElse(""));
            }
        } finally {
            writing = false;
        }
        answer();
    }

    /** Today, one and two weeks, one, three and six months from now and the last day, as far as the product lives. */
    private static List<LocalDate> days(ProductSituation situation) {
        LocalDate today = situation.today();
        LocalDate last = situation.lastDay().orElse(LocalDate.MAX);
        return Stream.concat(Stream.of(today, today.plusWeeks(1), today.plusWeeks(2), today.plusMonths(1), today.plusMonths(3), today.plusMonths(6))
                .filter(date -> date.isBefore(last)), Stream.of(last).filter(date -> !date.equals(LocalDate.MAX))).toList();
    }

    private void answer() {
        if (situation == null || day.getValue() == null) return;
        boolean forwards = given == underlying;
        Optional<BigDecimal> asked = typed(given);
        Optional<BigDecimal> found = asked.flatMap(value -> forwards ? situation.priceAt(value, day.getValue()) : situation.underlyingAt(value, day.getValue()));
        write(forwards ? price : underlying, found.map(value -> forwards ? ProductFigures.number(value, ProductFigures.digits(situation)) : ProductFigures.underlying(value)).orElse(""));
        Optional<Figure> outcome = (forwards ? asked : found).flatMap(level -> situation.valueAt(level, day.getValue())).map(value -> ProductFigures.outcome(value, situation));
        result.setVisible(outcome.isPresent());
        outcome.ifPresent(figure -> ProductView.show(result, new Figure("", figure.explanation(), "", figure.tone(), false)));
        if (outcome.isEmpty()) result.setText("");
    }

    private void write(TextField field, String text) {
        writing = true;
        try {
            if (!field.getText().equals(text)) field.setText(text);
        } finally {
            writing = false;
        }
    }

    private static Optional<BigDecimal> typed(TextField field) {
        try {
            return Optional.of(AlertText.readPositive(field.getText(), "Kurs"));
        } catch (IllegalArgumentException unfinished) {
            return Optional.empty();
        }
    }
}
