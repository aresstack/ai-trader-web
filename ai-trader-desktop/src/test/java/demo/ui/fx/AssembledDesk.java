package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.trading.DemoTradingData;
import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.TradingMode;

import java.nio.file.Path;

/** The trading services as the application puts them together, on demo data at the fixtures' moment. */
public record AssembledDesk(TradingDesk desk, TradingData data) implements AutoCloseable {
    public static AssembledDesk demo(Path home) {
        TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
        TradingData data = DemoTradingData.create(environment);
        return new AssembledDesk(TradingDeskAssembly.create(environment, home.resolve("trading"), data), data);
    }

    @Override public void close() {
        try {
            data.close();
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }
}
