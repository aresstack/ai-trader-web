package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.DataPath;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Everything a {@link FeedTradingData} reads from: the application's existing ports and account
 * reading, plus the readers for what the broker stream does not deliver. Live and demo differ
 * only in what they put in here.
 *
 * @param source       short name of the quote and history source, shown per value
 * @param costs        the broker's cost information as delivered by the adapter; it is guarded
 *                     against outdated answers by the data supply
 * @param sheets       reads a provider's master data page; slow, cached by the data supply
 * @param connected    whether the broker session is up
 * @param paths        every data path with how well it is proven
 * @param fixedQuality quality of every delivered market value regardless of provider markers,
 *                     {@link DataQuality#FIXTURE} for demo data; {@code null} for live data
 * @param freshness    how old bid and ask may be before they stop counting as fresh
 */
public record DataSources(String source, InstrumentSearchPort search, ListingPort listings, MarketDataPort quotes,
                          HistoricalDataPort history, AccountReading account, OrderCostPort costs,
                          OrderCapabilitiesPort capabilities, Function<InstrumentRef, Optional<ProductSheet>> sheets,
                          UnderlyingResolver underlyings, FxSource fx, Function<String, TradingCalendar> calendars,
                          BooleanSupplier connected, Supplier<List<DataPath>> paths, DataQuality fixedQuality,
                          Duration freshness) {
    public DataSources {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(search, "search");
        Objects.requireNonNull(listings, "listings");
        Objects.requireNonNull(quotes, "quotes");
        Objects.requireNonNull(history, "history");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(costs, "costs");
        Objects.requireNonNull(capabilities, "capabilities");
        Objects.requireNonNull(sheets, "sheets");
        Objects.requireNonNull(underlyings, "underlyings");
        Objects.requireNonNull(calendars, "calendars");
        Objects.requireNonNull(connected, "connected");
        Objects.requireNonNull(paths, "paths");
    }
}
