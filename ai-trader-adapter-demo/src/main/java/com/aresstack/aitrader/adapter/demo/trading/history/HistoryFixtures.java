package com.aresstack.aitrader.adapter.demo.trading.history;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.history.ImportSource;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;

import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Synthetic export files and imported rows for the history package. The layouts follow the shape
 * of the broker's downloads (preamble, semicolons, quotes, German numbers, newest row first), the
 * content is invented: demo depot, demo products, round numbers.
 *
 * <p>Reference case: buy 100 at 2 EUR, buy 50 at 3 EUR, sell 120 at 4 EUR, no costs. FIFO cost of
 * the pieces sold is 260 EUR, the result 220 EUR, and 30 pieces at 3 EUR remain.
 */
public final class HistoryFixtures {
    public static final String DEPOT = "9990001";
    public static final Charset WINDOWS = Charset.forName("windows-1252");
    public static final LocalDate FIRST_BUY = LocalDate.of(2026, 2, 2);
    public static final LocalDate SECOND_BUY = LocalDate.of(2026, 2, 4);
    public static final LocalDate SALE = LocalDate.of(2026, 2, 11);

    private HistoryFixtures() {
    }

    /** The reference case as a turnover overview, newest row first, the way the download lists it. */
    public static String turnoverOverview() {
        return String.join("\r\n",
                "\"Umsätze Depot\";\"Depot " + DEPOT + "\";",
                "\"Zeitraum\";\"01.01.2026 - 31.03.2026\";",
                "",
                "\"Buchungstag\";\"Geschäftstag\";\"Stück / Nom.\";\"Bezeichnung\";\"WKN\";\"Währung\";\"Ausführungskurs\";\"Umsatz in EUR\";",
                "\"13.02.2026\";\"11.02.2026\";\"-120\";\"Demo Discount-Call 1\";\"DEMO01\";\"EUR\";\"4,00\";\"480,00\";",
                "\"06.02.2026\";\"04.02.2026\";\"50\";\"Demo Discount-Call 1\";\"DEMO01\";\"EUR\";\"3,00\";\"150,00\";",
                "\"04.02.2026\";\"02.02.2026\";\"100\";\"Demo Discount-Call 1\";\"DEMO01\";\"EUR\";\"2,00\";\"200,00\";",
                "");
    }

    /** The sale of the reference case as the tax detail view reports it. */
    public static String taxDetail() {
        return String.join("\r\n",
                "\"Steuerliche Detailansicht\";\"Depot " + DEPOT + "\";",
                "",
                "\"Steuerdatum\";\"Geschäftstag\";\"Vorgang\";\"Stück\";\"Bezeichnung\";\"WKN\";\"Veräußerungserlös\";\"Gewinn/Verlust\";\"Steuern\";",
                "\"13.02.2026\";\"11.02.2026\";\"Verkauf\";\"-120\";\"Demo Discount-Call 1\";\"DEMO01\";\"480,00\";\"220,00\";\"-58,03\";",
                "");
    }

    /** A text in the character set of the broker's downloads. */
    public static byte[] windows(String text) {
        return text.getBytes(WINDOWS);
    }

    public static ImportSource source(ImportSource.Kind kind, String checksum) {
        return new ImportSource(kind, "demo-" + checksum + ".csv", checksum, "1", "windows-1252", TradingFixtures.NOW);
    }

    /** The reference case as imported rows of one turnover overview, in file order (newest first). */
    public static List<ImportedTrade> referenceTrades() {
        ImportSource source = source(ImportSource.Kind.TURNOVER_OVERVIEW, "demo-file-1");
        List<ImportedTrade> trades = new ArrayList<>();
        trades.add(trade(source, 5, TradingFixtures.PRODUCT, OrderDraft.Side.SELL, "120", "4", SALE));
        trades.add(trade(source, 6, TradingFixtures.PRODUCT, OrderDraft.Side.BUY, "50", "3", SECOND_BUY));
        trades.add(trade(source, 7, TradingFixtures.PRODUCT, OrderDraft.Side.BUY, "100", "2", FIRST_BUY));
        return trades;
    }

    /** One row without costs, time or order reference; the turnover is quantity times price. */
    public static ImportedTrade trade(ImportSource source, int line, InstrumentRef instrument, OrderDraft.Side side, String quantity,
                                      String price, LocalDate day) {
        return trade(source, line, instrument, side, quantity, price, day, null, "", null);
    }

    /**
     * @param time  execution time; {@code null} when the file has none
     * @param costs costs the file states; {@code null} when it states none
     */
    public static ImportedTrade trade(ImportSource source, int line, InstrumentRef instrument, OrderDraft.Side side, String quantity,
                                      String price, LocalDate day, LocalDateTime time, String orderId, String costs) {
        BigDecimal pieces = new BigDecimal(quantity);
        BigDecimal each = new BigDecimal(price);
        return new ImportedTrade(source.sha256() + "-" + line, source, line, DEPOT, new InstrumentRef("", instrument.wkn(), "", instrument.name()),
                side, pieces, each, new Money(pieces.multiply(each), "EUR"), day, day.plusDays(2), null, Optional.ofNullable(time),
                Optional.ofNullable(costs).map(Money::eur), Optional.empty(), Optional.empty(), orderId);
    }
}
