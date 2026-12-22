package com.aresstack.aitrader.adapter.comdirect.history;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.history.ImportSource;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;

/**
 * The tax detail view. It is recognised by its tax columns. A row that reports a tax result is a
 * disposal whatever the sign of its quantity; otherwise a negative quantity is a disposal and a
 * positive one an acquisition.
 */
final class TaxDetailReader extends ComdirectExportReader {
    TaxDetailReader(Clock clock) {
        super(clock);
    }

    @Override public ImportSource.Kind kind() {
        return ImportSource.Kind.TAX_DETAIL;
    }

    @Override boolean matches(Map<Column, Integer> columns) {
        return columns.containsKey(Column.TAX_RESULT) || columns.containsKey(Column.TAX_DATE);
    }

    @Override OrderDraft.Side sideOf(BigDecimal signedQuantity, Optional<BigDecimal> taxResult) {
        if (taxResult.isPresent()) return OrderDraft.Side.SELL;
        return signedQuantity.signum() > 0 ? OrderDraft.Side.BUY : OrderDraft.Side.SELL;
    }

    @Override String signRule() {
        return "Steuerliche Detailansicht: Zeile mit steuerlichem Ergebnis ist eine Veräußerung, sonst Abgang negativ";
    }
}
