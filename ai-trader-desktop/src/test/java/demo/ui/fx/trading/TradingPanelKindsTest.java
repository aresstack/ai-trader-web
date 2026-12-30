package demo.ui.fx.trading;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import demo.ui.fx.shell.PerspectiveView;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Every panel kind of the trading system has an icon and a default place, without a toolkit. */
class TradingPanelKindsTest {
    @Test void everyKindHasAnIconAndAPlace() {
        for (PanelKind kind : List.of(PanelKind.TRADE_PLAN, PanelKind.PRODUCT_COMPARISON, PanelKind.POSITIONS,
                PanelKind.STRATEGIES, PanelKind.EVALUATION)) {
            assertFalse(PerspectiveView.icon(kind).isBlank(), kind.name());
            assertNotNull(PerspectiveTemplates.defaultPlacement(kind), kind.name());
            assertEquals(kind == PanelKind.STRATEGIES || kind == PanelKind.EVALUATION, kind.instrumentBound(), kind.name());
        }
    }
}
