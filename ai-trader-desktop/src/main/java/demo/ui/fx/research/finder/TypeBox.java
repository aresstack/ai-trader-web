package demo.ui.fx.research.finder;

import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import demo.ui.fx.ui.CompactComboBox;
import javafx.scene.control.Tooltip;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/** The types of certificates the provider has a form for, each with a sentence on what it is good for. */
final class TypeBox extends CompactComboBox<FinderOption> {
    private boolean filling;

    TypeBox(Consumer<String> chosen) {
        super(FinderOption::label);
        setId("criteria-type");
        setAccessibleText("Art");
        setMinWidth(0);
        setMaxWidth(Double.MAX_VALUE);
        setVisibleRowCount(8);
        setCellFactory(list -> new ExplainedEntry<>() {
            @Override Explained explain(FinderOption type) {
                return new Explained(type.label(), purpose(type), risk(type), true);
            }
        });
        valueProperty().addListener((observable, before, type) -> {
            setTooltip(type == null ? null : new Tooltip(tip(type)));
            if (!filling && type != null && !type.equals(before)) chosen.accept(type.value());
        });
    }

    /** What the provider offers and which of it the form is for, without telling anybody. */
    void show(FinderForm form) {
        filling = true;
        if (!form.productTypes().equals(getItems())) getItems().setAll(form.productTypes());
        setValue(form.productTypes().stream().filter(type -> type.value().equals(form.productType())).findFirst().orElse(null));
        filling = false;
    }

    /** One type of the provider may hold two kinds of products, e.g. knock-outs and factor certificates. */
    private static List<ProductFamily> families(FinderOption type) {
        return type.value().isBlank() ? List.of() : Arrays.stream(ProductFamily.values()).filter(family -> family.providerType(List.of(type)).isPresent()).toList();
    }

    static String purpose(FinderOption type) {
        List<ProductFamily> families = families(type);
        if (families.isEmpty()) return "Alle Arten in einer Liste.";
        return families.size() == 1 ? families.getFirst().purpose() : String.join("\n", families.stream().map(family -> family.plural() + ": " + family.purpose()).toList());
    }

    private static String risk(FinderOption type) {
        List<ProductFamily> families = families(type);
        return families.size() == 1 ? families.getFirst().risk() : String.join("\n", families.stream().map(family -> family.plural() + ": " + family.risk()).toList());
    }

    private static String tip(FinderOption type) {
        String risk = risk(type);
        return purpose(type) + (risk.isEmpty() ? "" : "\n" + risk);
    }
}
