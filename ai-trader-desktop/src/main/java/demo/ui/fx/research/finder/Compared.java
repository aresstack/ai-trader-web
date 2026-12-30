package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.KeyFigures;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductPurchase;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A product that is looked at beside others, with the purchase all its figures come from.
 *
 * @param slot    number of its colour, which it keeps as long as it is there; {@link #SHARE} for the underlying itself
 * @param chosen  the product that stands in the foreground
 * @param held    it stays when the user chooses another one
 * @param figures its key figures; empty for the underlying itself
 */
record Compared(String key, String name, int slot, boolean chosen, boolean held, ProductPurchase purchase, List<KeyFigures.Figure> figures) {
    static final int SHARE = -1;
    /** So many products have a colour of their own, the chosen one included. */
    static final int SLOTS = 5;

    /**
     * What is to be looked at.
     *
     * @param answer  the answer to an expectation, maybe to an earlier one
     * @param current whether it is that to the present expectation
     */
    record Wanted(String key, String name, int slot, boolean chosen, boolean held, ProductAnswer answer, boolean current) {
    }

    /** Works out the purchases, a few milliseconds each. A product that cannot be worked out any more is left out. */
    static List<Compared> of(PayoffView.Subject subject, DerivativeAnalysis analysis) {
        List<Compared> compared = new ArrayList<>();
        MarketInputs inputs = subject.inputs();
        Expectation expectation = subject.expectation();
        for (Wanted each : subject.wanted()) {
            ProductAnswer known = each.answer();
            (each.current() ? Optional.of(known) : analysis.answer(known.terms(), known.bid(), known.ask(), inputs, expectation, new ArrayList<>()))
                    .flatMap(answer -> analysis.purchase(answer, expectation.stake(), inputs))
                    .ifPresent(purchase -> compared.add(new Compared(each.key(), each.name(), each.slot(), each.chosen(), each.held(), purchase,
                            each.slot() == SHARE ? List.of() : KeyFigures.of(purchase, subject.unit(), inputs.fxRate().value(), subject.today()))));
        }
        return compared;
    }
}
