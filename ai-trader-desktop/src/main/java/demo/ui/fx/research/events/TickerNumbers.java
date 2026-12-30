package demo.ui.fx.research.events;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/** The ISINs of US tickers from a list the application ships with; read once, when first needed. */
final class TickerNumbers {
    private final Supplier<Map<String, String>> list;
    private Map<String, String> numbers;

    /** @param list ISIN by ticker, blank where it is not known; may take a moment */
    TickerNumbers(Supplier<Map<String, String>> list) {
        this.list = list;
    }

    /** Empty when the list does not know the ticker or its ISIN. */
    synchronized String isinOf(String ticker) {
        if (numbers == null) {
            Map<String, String> read = new HashMap<>();
            list.get().forEach((symbol, isin) -> {
                if (!isin.isBlank()) read.put(plain(symbol), isin);
            });
            numbers = read;
        }
        return numbers.getOrDefault(plain(ticker), "");
    }

    /** Share classes are written BRK-B, BRK.B or BRK/B depending on the source. */
    private static String plain(String ticker) {
        return ticker == null ? "" : ticker.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
    }
}
