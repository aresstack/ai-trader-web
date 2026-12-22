package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** German number texts for the messages of the cost package. */
final class Text {
    private Text() {
    }

    /** Amount with two decimals and currency, e.g. "1.060,00 EUR". */
    static String money(Money money) {
        return amount(money.amount()) + " " + money.currency();
    }

    static String amount(BigDecimal value) {
        DecimalFormat format = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(value);
    }

    /** A price with as many decimals as it carries, at least two. */
    static String price(BigDecimal value) {
        BigDecimal plain = value.stripTrailingZeros();
        int scale = Math.max(2, plain.scale());
        DecimalFormat format = new DecimalFormat("#,##0." + "0".repeat(scale), DecimalFormatSymbols.getInstance(Locale.GERMANY));
        return format.format(plain);
    }

    static String pieces(BigDecimal value) {
        return new DecimalFormat("#,##0.####", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }
}
