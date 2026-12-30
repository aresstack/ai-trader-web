package demo.ui.fx.trading;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TradingTextTest {
    @Test void numbersAreReadAsGermansWriteThem() {
        read("5000", "5.000");
        read("5000.50", "5.000,50 €");
        read("1234567.5", "1.234.567,5");
        read("-2500", "−2.500 €");
        read("49.90", "49,90");
        read("5000", "5000");
        read("12.5", "12.5 %");
        read("1234.56", "1234.56");
        read("0.125", "0.125");
        read("0.01", "0,01");
        read("112.3456", "112,3456");
        for (String wrong : List.of("", " ", "viel", "5.00.0", "1.2,3", "1,2,3", "5.000.00", "€")) {
            assertTrue(TradingText.parse(wrong).isEmpty(), wrong);
        }
        assertTrue(TradingText.parse(null).isEmpty());
    }

    @Test void whatIsWrittenIntoAFieldIsReadBackUnchanged() {
        for (String value : List.of("5000", "1234567.89", "0.5", "100", "2.1", "0.0123")) {
            assertEquals(0, new BigDecimal(value).compareTo(TradingText.parse(TradingText.input(new BigDecimal(value))).orElseThrow()), value);
            // The same holds for the way prices and pieces are shown.
            assertEquals(0, new BigDecimal(value).compareTo(TradingText.parse(TradingText.price(new BigDecimal(value))).orElseThrow()), value);
        }
    }

    private static void read(String expected, String typed) {
        assertEquals(0, new BigDecimal(expected).compareTo(TradingText.parse(typed).orElseThrow(() -> new AssertionError("unread: " + typed))), typed);
    }
}
