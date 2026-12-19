package demo.ui.fx.account;

import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TradeActivityControllerTest {
    @Test void positionsCarryThePortfolioCurrencyAndSkipIncompleteEntries() {
        AccountPortfolio portfolio = new AccountPortfolio(BigDecimal.TEN, "EUR", Arrays.asList(
                new AccountPosition("SYN", new BigDecimal("4"), new BigDecimal("12.5"), BigDecimal.TEN),
                new AccountPosition(null, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE),
                new AccountPosition("OTHER", null, BigDecimal.ONE, BigDecimal.ONE)));
        List<TradeActivity.Position> positions = TradeActivityController.positions(portfolio);
        assertEquals(List.of(new TradeActivity.Position("SYN", new BigDecimal("4"), new BigDecimal("12.5"), "EUR")), positions);
        assertTrue(TradeActivityController.positions(null).isEmpty());
        assertTrue(TradeActivityController.positions(new AccountPortfolio(BigDecimal.ZERO, "EUR", List.of())).isEmpty());
    }
}
