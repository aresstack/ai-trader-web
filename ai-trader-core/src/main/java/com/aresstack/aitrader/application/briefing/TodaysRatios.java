package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/**
 * What a share costs today against what its company has earned in the last twelve months and owns now. A provider states
 * such ratios for whole years only. One that sets the price against a loss says nothing and is left out.
 */
final class TodaysRatios {
    private TodaysRatios() {
    }

    static Map<CompanyFigure, BigDecimal> of(SharePrices prices, CompanyFigures figures) {
        Map<CompanyFigure, BigDecimal> ratios = new EnumMap<>(CompanyFigure.class);
        BigDecimal pieces = Valuation.shares(figures, 0);
        put(ratios, CompanyFigure.PE, against(prices, figures, CompanyFigure.EPS, BigDecimal.ONE));
        put(ratios, CompanyFigure.PS, against(prices, figures, CompanyFigure.REVENUE, pieces));
        put(ratios, CompanyFigure.PB, against(prices, figures, CompanyFigure.EQUITY, pieces));
        put(ratios, CompanyFigure.PCF, against(prices, figures, CompanyFigure.CASH_FLOW, pieces));
        figures.running(CompanyFigure.DIVIDEND).flatMap(paid -> prices.today(paid.unit()).filter(price -> price.value().signum() > 0).map(price -> percent(paid.value(), price.value())))
                .ifPresent(yield -> ratios.put(CompanyFigure.DIVIDEND_YIELD, yield));
        figures.running(CompanyFigure.REVENUE).filter(sold -> pieces != null).flatMap(sold -> prices.today(sold.unit())).map(price -> price.value().multiply(pieces))
                .ifPresent(worth -> put(ratios, CompanyFigure.MARKET_VALUE, Optional.of(worth)));
        Optional<CompanyFigures.Year> own = figures.running(CompanyFigure.EQUITY).filter(equity -> equity.value().signum() > 0);
        own.flatMap(equity -> figures.running(CompanyFigure.NET_INCOME).filter(profit -> CompanyFigures.currency(profit.unit()).equals(CompanyFigures.currency(equity.unit())))
                .map(profit -> percent(profit.value(), equity.value()))).ifPresent(gained -> ratios.put(CompanyFigure.EQUITY_RETURN, gained));
        return ratios;
    }

    private static Optional<BigDecimal> against(SharePrices prices, CompanyFigures figures, CompanyFigure figure, BigDecimal pieces) {
        return pieces == null ? Optional.empty() : figures.running(figure).flatMap(value -> Valuation.multiple(prices, value, pieces)).map(Valuation.Multiple::value);
    }

    private static void put(Map<CompanyFigure, BigDecimal> ratios, CompanyFigure figure, Optional<BigDecimal> value) {
        value.filter(ratio -> ratio.signum() > 0).ifPresent(ratio -> ratios.put(figure, ratio));
    }

    private static BigDecimal percent(BigDecimal part, BigDecimal whole) {
        return part.movePointRight(2).divide(whole, MathContext.DECIMAL32);
    }
}
