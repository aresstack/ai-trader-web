package com.aresstack.aitrader.adapter.finviz.screener;

import com.aresstack.aitrader.adapter.finviz.shared.CopiedTable;
import com.aresstack.aitrader.application.research.screener.ScreenerPort.ScreenerException;
import com.aresstack.aitrader.domain.research.screener.EarningsDate;
import com.aresstack.aitrader.domain.research.screener.ScreenerRow;
import com.aresstack.aitrader.domain.research.screener.ScreenerTable;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Turns a Finviz result table (copied from the screener page or exported as CSV) into screener
 * rows. Columns are found by their heading, so any view works; the ticker column is required.
 */
final class FinvizTable {
    static final String NO_EARNINGS_COLUMN = "Die Tabelle enthält keine Earnings-Spalte; Berichtstermine liegen für diesen Abruf nicht vor.";
    private static final Pattern SYMBOL = Pattern.compile("[A-Za-z][A-Za-z0-9.\\-/]{0,11}");
    private static final List<String> TICKER = List.of("ticker", "symbol");
    private static final List<String> COMPANY = List.of("company", "name");
    private static final List<String> EXCHANGE = List.of("exchange");
    private static final List<String> EARNINGS = List.of("earnings", "earnings date");

    private FinvizTable() {
    }

    static ScreenerTable read(String text, ScreenerTable.Access mode, LocalDate today) {
        if (text == null || text.isBlank()) throw new ScreenerException("Es wurde keine Tabelle eingefügt.");
        CopiedTable table;
        try {
            table = CopiedTable.read(text, TICKER);
        } catch (CopiedTable.MixedColumns mixed) {
            throw new ScreenerException(mixed.getMessage());
        }
        Integer total = table.reportedTotal();
        if (!table.hasHeader()) {
            if (total != null && total == 0) {
                return new ScreenerTable(List.of(), List.of(), 0, true, true, mode, "", List.of());
            }
            throw new ScreenerException("Keine Ergebnistabelle erkannt. Bitte die Tabelle mit ihrer Kopfzeile (Spalte „Ticker“) kopieren.");
        }
        String ticker = table.column(TICKER), company = table.column(COMPANY), exchange = table.column(EXCHANGE),
                earnings = table.column(EARNINGS);
        List<ScreenerRow> rows = new ArrayList<>();
        for (Map<String, String> cells : table.rows()) {
            String symbol = cells.get(ticker);
            if (!SYMBOL.matcher(symbol).matches()) continue;
            EarningsDate date = earnings == null ? EarningsDate.unknown() : FinvizEarnings.parse(cells.get(earnings), today);
            rows.add(new ScreenerRow(rows.size() + 1, symbol, exchange == null ? "" : cells.get(exchange),
                    company == null ? "" : cells.get(company), date, cells));
        }
        List<String> notes = earnings == null ? List.of(NO_EARNINGS_COLUMN) : List.of();
        return new ScreenerTable(table.header(), rows, total, table.contiguous(), total != null && total == 0, mode, "", notes);
    }
}
