package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

/**
 * The product group a tariff rule names, for a product with or without terms. The mapping itself
 * is {@link ProductType#tariffGroupOf(ProductType, String)}; this only picks what is known.
 */
final class ProductGroups {
    private ProductGroups() {
    }

    static String of(DerivativeTerms terms, Instrument instrument) {
        return ProductType.tariffGroupOf(terms == null ? null : terms.type(), instrument == null ? "" : instrument.type());
    }
}
