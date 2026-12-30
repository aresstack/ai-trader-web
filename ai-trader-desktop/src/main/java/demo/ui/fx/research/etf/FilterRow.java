package demo.ui.fx.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfFund;
import demo.ui.fx.research.etf.EtfDesk.Fund;
import demo.ui.fx.research.etf.FundFilter.Swap;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.scene.layout.FlowPane;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

/** The second level of the choice: what a fund may cost, how large it has to be, how it follows its index and whose it is. */
final class FilterRow extends FlowPane {
    private static final double[] CHARGES = {0.1, 0.2, 0.3, 0.5}, SIZES = {100, 500, 1000, 10_000};

    private final ChoiceMenu<Double> charges = new ChoiceMenu<>("Kosten im Jahr");
    private final ChoiceMenu<Double> size = new ChoiceMenu<>("Größe des ETF");
    private final ChoiceMenu<Swap> swap = new ChoiceMenu<>("Wie der ETF seinem Index folgt");
    private final ChoiceMenu<String> company = new ChoiceMenu<>("Anbieter");
    private Consumer<FundFilter> onChanged = filter -> { };
    private FundFilter filter = FundFilter.NONE;

    FilterRow() {
        super(6, 4);
        charges.add(Double.NaN, "Kosten egal");
        for (double most : CHARGES) charges.add(most, "bis " + EtfText.charges(BigDecimal.valueOf(most)));
        size.add(Double.NaN, "Jede Größe");
        for (double least : SIZES) size.add(least, "ab " + (least < 1000 ? (int) least + " Mio. €" : (int) least / 1000 + " Mrd. €"));
        String bank = "Mit einem Swap kauft der ETF die Aktien nicht selbst, eine Bank sichert ihm die Entwicklung des Index zu.";
        swap.entries(List.of(new ChoiceMenu.Entry<>(Swap.ANY, "Mit und ohne Swap", "", bank), new ChoiceMenu.Entry<>(Swap.WITHOUT, "Ohne Swap", "", bank),
                new ChoiceMenu.Entry<>(Swap.ONLY, "Nur mit Swap", "", bank)));
        company.add("", "Alle Anbieter");
        charges.setId("etf-filter-charges");
        size.setId("etf-filter-size");
        swap.setId("etf-filter-swap");
        company.setId("etf-filter-company");
        charges.setOnChosen(value -> changed());
        size.setOnChosen(value -> changed());
        swap.setOnChosen(value -> changed());
        company.setOnChosen(value -> changed());
        getChildren().addAll(charges, size, swap, company);
    }

    void onChanged(Consumer<FundFilter> listener) {
        onChanged = listener;
    }

    private void changed() {
        filter = new FundFilter(filter.distribution(), charges.wanted(), size.wanted(), swap.wanted(), company.wanted());
        onChanged.accept(filter);
    }

    /** Shows this choice without telling the listener. */
    void show(FundFilter next) {
        filter = next;
        charges.setWanted(next.charges());
        size.setWanted(next.size());
        swap.setWanted(next.swap());
        company.setWanted(next.company());
    }

    /** Offers the companies whose funds are in the list, and the one that is chosen. */
    void companies(List<Fund> list) {
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        list.stream().map(Fund::about).map(EtfFund::company).flatMap(Optional::stream).forEach(names::add);
        if (!filter.company().isEmpty()) names.add(filter.company());
        company.entries(names.stream().map(name -> new ChoiceMenu.Entry<>(name, name, "", "")).toList());
        company.setWanted(filter.company());
    }
}
