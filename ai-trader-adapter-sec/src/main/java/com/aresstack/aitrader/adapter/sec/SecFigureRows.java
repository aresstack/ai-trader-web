package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.domain.research.screener.StockFigures;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;

/** One line of the shipped figures: numbers with four digits that count, empty where a figure is unknown. */
final class SecFigureRows {
    static final String HEADER = "# ISIN <tab> last day <tab> shares <tab> profit of twelve months <tab> revenue of twelve months <tab> "
            + "profit growth % <tab> revenue growth % <tab> dividend per share <tab> equity <tab> currency of the amounts";

    private SecFigureRows() {
    }

    static String write(StockFigures figures) {
        return String.join("\t", figures.isin(), figures.asOf() == null ? "" : figures.asOf().toString(), number(figures.shares(), 6),
                number(figures.netIncome(), 5), number(figures.revenue(), 5), number(figures.netIncomeGrowth(), 3),
                number(figures.revenueGrowth(), 3), number(figures.dividend(), 5), number(figures.equity(), 5), figures.currency());
    }

    static StockFigures read(String line, String source) {
        String[] row = line.split("\t", -1);
        return new StockFigures(row[0], row[9], row[1].isEmpty() ? null : LocalDate.parse(row[1]), number(row[2]), Double.NaN, number(row[3]),
                number(row[4]), number(row[5]), number(row[6]), number(row[7]), number(row[8]), source);
    }

    private static String number(double value, int digits) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return "";
        return value == 0 ? "0" : new BigDecimal(value).round(new MathContext(digits)).stripTrailingZeros().toPlainString();
    }

    private static double number(String text) {
        return text.isEmpty() ? Double.NaN : Double.parseDouble(text);
    }
}
