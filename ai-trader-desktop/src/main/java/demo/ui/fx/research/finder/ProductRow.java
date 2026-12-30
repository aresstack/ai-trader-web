package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;

import java.util.Optional;
import java.util.function.Function;

/**
 * One line of the results: a product, the share itself for comparison, a kind of which nothing was found, or the offer
 * to show the rest of a kind.
 *
 * @param product {@code null} for a kind without a product and for the rest
 * @param missing why there is none; empty otherwise
 * @param more    how many products stand behind this line; zero for every other line
 */
record ProductRow(ProductFamily family, FittingProduct product, String missing, int more) {
    static ProductRow of(FittingProduct product) {
        return new ProductRow(product.family(), product, "", 0);
    }

    static ProductRow missing(ProductFamily family, String reason) {
        return new ProductRow(family, null, reason, 0);
    }

    static ProductRow more(ProductFamily family, int count) {
        return new ProductRow(family, null, "", count);
    }

    /** Stays the same while the product is in the list, whatever its figures do. */
    String key() {
        if (more > 0) return family.name() + "+";
        return family == ProductFamily.SHARE || product == null ? family.name() : product.product().key();
    }

    /** Something that can be bought from here: a product, not the share or a gap. */
    boolean buyable() {
        return product != null && family != ProductFamily.SHARE;
    }

    <T> Optional<T> answer(Function<ProductAnswer, T> figure) {
        return product == null ? Optional.empty() : Optional.ofNullable(figure.apply(product.answer()));
    }
}
