package com.aresstack.aitrader.adapter.comdirect.history;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.history.ImportSource;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;

/**
 * The depot's turnover overview. Its quantity is signed from the depot's point of view: pieces
 * that came in are positive (buy), pieces that left are negative (sell).
 */
final class TurnoverOverviewReader extends ComdirectExportReader {
    TurnoverOverviewReader(Clock clock) {
        super(clock);
    }

    @Override public ImportSource.Kind kind() {
        return ImportSource.Kind.TURNOVER_OVERVIEW;
    }

    @Override boolean matches(Map<Column, Integer> columns) {
        return !columns.containsKey(Column.TAX_RESULT) && !columns.containsKey(Column.TAX_DATE);
    }

    @Override OrderDraft.Side sideOf(BigDecimal signedQuantity, Optional<BigDecimal> taxResult) {
        return signedQuantity.signum() > 0 ? OrderDraft.Side.BUY : OrderDraft.Side.SELL;
    }

    @Override String signRule() {
        return "Umsatzübersicht: Zugang positiv, Abgang negativ";
    }
}
