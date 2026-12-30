package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;

import java.util.Optional;
import java.util.function.Function;

/**
 * One line of the results: a product, the share itself for comparison, or a kind of which nothing was found.
 *
 * @param product {@code null} for a kind without a product
 * @param missing why there is none; empty otherwise
 */
record ProductRow(ProductFamily family, FittingProduct product, String missing) {
    static ProductRow of(FittingProduct product) {
        return new ProductRow(product.family(), product, "");
    }

    static ProductRow missing(ProductFamily family, String reason) {
        return new ProductRow(family, null, reason);
    }

    /** Stays the same while the product is in the list, whatever its figures do. */
    String key() {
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
