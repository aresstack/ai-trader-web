package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.product.ProductSuccessors;

import java.util.concurrent.Executor;

/**
 * What every view of a product works with.
 *
 * @param overview finds the underlying the user names when nobody else could tell it
 */
record ProductDesk(ProductLinks links, ProductSituations situations, ProductSuccessors successors, ProductOrders orders, MarketOverview overview,
                   Executor worker) {
}
