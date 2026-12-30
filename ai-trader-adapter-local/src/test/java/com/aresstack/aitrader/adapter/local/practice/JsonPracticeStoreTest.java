package com.aresstack.aitrader.adapter.local.practice;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticeExit;
import com.aresstack.aitrader.application.practice.PracticeMarket;
import com.aresstack.aitrader.application.practice.PracticeStore;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.TrailingOffset;
import com.aresstack.aitrader.domain.practice.PracticeAccount;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeDay;
import com.aresstack.aitrader.domain.practice.PracticeFees;
import com.aresstack.aitrader.domain.practice.PracticeInstrument;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import com.aresstack.aitrader.domain.practice.PracticeSettings;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the program finds again after a restart. */
class JsonPracticeStoreTest {
    private static final Instant NOW = Instant.parse("2026-03-02T09:30:00Z");
    private static final Instrument SHARE = new Instrument("DEMO-A", "Demo Aktie", "Xetra", "EUR", "DE000DEMO0A1", "DEMO0A", BigDecimal.ONE,
            List.of("XETRA"), "DEA", "Aktie", "");
    private static final Listing XETRA = new Listing(new ListingId("DEMO-A@XETRA"), "DEMO-A", "XETRA", "Xetra", "EUR", BigDecimal.ONE);

    @TempDir Path folder;

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private PracticeStore store() {
        return PracticeStorage.accounts(folder);
    }

    private static PracticeAccount rich(int number) {
        PracticeOrder.Terms trailing = new PracticeOrder.Terms(XETRA, OrderDraft.Side.SELL, OrderDraft.Type.TRAILING_STOP, d("10"), null, null,
                new TrailingOffset(d("2.50"), TrailingOffset.Unit.PERCENT), OrderDraft.Validity.GOOD_TILL_DATE, LocalDate.of(2026, 4, 30), null);
        PracticeOrder.Terms market = new PracticeOrder.Terms(XETRA, OrderDraft.Side.BUY, OrderDraft.Type.MARKET, d("10"), null, null, null,
                OrderDraft.Validity.GOOD_FOR_DAY, null, OrderDraft.Restriction.FILL_OR_KILL);
        PracticeOrder filled = new PracticeOrder(number + "-2", "request", "", "Idee: Rücksetzer", market, PracticeOrder.State.FILLED, null, false,
                NOW, NOW, NOW, NOW, NOW.plusSeconds(60), List.of(new PracticeOrder.Fill(number + "-3", d("10"), d("100.10"), NOW)), "");
        PracticeOrder waiting = new PracticeOrder(number + "-4", "", number + "-2", "", trailing, PracticeOrder.State.WORKING, d("97.50"), true, NOW,
                NOW, NOW, NOW, null, List.of(), "Wartet auf die Eröffnung.");
        DerivativeTerms terms = new DerivativeTerms(new InstrumentRef("DEMO-W", "DEMO0W", "DE000DEMO0W1", "Demo Turbo"), ProductType.TURBO_LONG,
                Optional.of(new UnderlyingId("DEMO-A")), "EUR", "EUR", d("80"), null, d("80.00"), d("0.1"), LocalDate.of(2026, 6, 19),
                LocalDate.of(2026, 6, 26), new Money(d("0.001"), "EUR"), false, false, "Demo Bank", Set.of("minimumAmount"), "Test", NOW);
        return new PracticeAccount(PracticeAccounts.numbered(number).value(), "Übung für Optionsscheine", "", NOW, d("25000.00"),
                new PracticeFees(d("4.90"), d("0.25"), d("9.90"), d("59.90")),
                List.of(PracticeBooking.start(number + "-1", NOW, d("25000.00")),
                        new PracticeBooking(number + "-3", PracticeBooking.Kind.BUY, NOW, "DEMO-A", number + "-2", d("10"), d("100.10"), "EUR", null,
                                d("-1010.90"), d("9.90"), true, true, "Nachgeholt.")),
                List.of(filled, waiting),
                Map.of("DEMO-A", new PracticeInstrument(SHARE, XETRA, new PracticeInstrument.Price(d("99.90"), d("100.00"), NOW, d("1")), terms,
                        NOW, NOW)),
                List.of(new PracticeDay(LocalDate.of(2026, 3, 1), d("25000.00")), new PracticeDay(LocalDate.of(2026, 3, 2), d("24988.10"))), 4);
    }

    @Test void everythingComesBackAsItWas() {
        store().save(rich(1));
        store().save(rich(3));
        assertEquals(List.of(rich(1), rich(3)), store().load());
    }

    @Test void theProgramFindsItsAccountAgainAfterARestart() {
        PracticeBroker before = broker();
        AccountId account = before.accounts().getFirst();
        before.place(account, "a", OrderDraft.builder(XETRA, OrderDraft.Side.BUY, OrderDraft.Type.MARKET, d("10")).build(),
                new PracticeExit(d("90"), d("120")), "Idee: Rücksetzer");
        before.place(account, "b", OrderDraft.builder(XETRA, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, d("5")).limit(d("95"))
                .validity(OrderDraft.Validity.GOOD_TILL_CANCELLED).build());
        before.settings(PracticeSettings.USUAL.confirming(PracticeSettings.Confirmation.TWO_CLICKS).selecting(account));
        List<String> orders = before.orders(account).stream().map(BrokerOrder::id).toList();
        BigDecimal cash = before.cash(account).getFirst().amount();
        before.close();

        PracticeBroker after = broker();
        assertEquals(List.of(account), after.accounts());
        assertEquals(cash, after.cash(account).getFirst().amount());
        assertEquals(orders, after.orders(account).stream().map(BrokerOrder::id).toList());
        assertEquals(before.positions(), after.positions());
        assertEquals(d("90"), after.positions().getFirst().stop());
        assertEquals(PracticeSettings.Confirmation.TWO_CLICKS, after.settings().confirmation());
        assertEquals(account.value(), after.settings().selected());
        after.close();
    }

    @Test void aDamagedAccountIsLeftAloneAndItsNumberStaysTaken() throws IOException {
        store().save(rich(1));
        Files.writeString(folder.resolve("uebung-2.json"), "{ not json");
        assertEquals(List.of(rich(1)), store().load());
        assertEquals(3, store().nextNumber());
        PracticeBroker broker = new PracticeBroker(store(), Clock.fixed(NOW, ZoneId.of("Europe/Berlin")), Runnable::run);
        assertEquals(PracticeAccounts.numbered(3), broker.open("Zweites", d("5000")));
        assertEquals("{ not json", Files.readString(folder.resolve("uebung-2.json")));
    }

    @Test void anAccountOfALaterVersionIsNotOverwritten() throws IOException {
        Files.createDirectories(folder);
        String later = "{\"schema\": 99, \"data\": {}}";
        Files.writeString(folder.resolve("uebung-1.json"), later);
        assertTrue(store().load().isEmpty());
        new PracticeBroker(store(), Clock.fixed(NOW, ZoneId.of("Europe/Berlin")), Runnable::run).close();
        assertEquals(later, Files.readString(folder.resolve("uebung-1.json")));
        assertEquals(List.of(PracticeAccounts.numbered(2)), store().load().stream().map(PracticeAccount::accountId).toList());
    }

    @Test void whatWasStartedOverOrDeletedStaysInTheArchive() throws IOException {
        PracticeStore store = store();
        store.save(rich(1));
        store.archive(rich(1));
        store.archive(rich(1));
        store.remove(rich(1));
        assertTrue(store.load().isEmpty());
        assertEquals(2, store.nextNumber());
        try (var files = Files.list(folder.resolve(JsonPracticeStore.ARCHIVE))) {
            assertEquals(2, files.filter(file -> file.toString().endsWith(".json")).count());
        }
    }

    @Test void withoutAFolderNothingIsKept() {
        PracticeStore store = PracticeStorage.accounts(null);
        store.save(rich(1));
        assertEquals(1, store.load().size());
        assertTrue(PracticeStorage.accounts(null).load().isEmpty());
        assertFalse(Files.exists(folder.resolve("uebung-1.json")));
    }

    private PracticeBroker broker() {
        PracticeBroker broker = new PracticeBroker(store(), Clock.fixed(NOW, ZoneId.of("Europe/Berlin")), Runnable::run);
        broker.attach(new OneQuote());
        return broker;
    }

    /** One share at 99 to 100 on an open exchange. */
    private static final class OneQuote implements PracticeMarket {
        private final QuoteSnapshot quote = new QuoteSnapshot(XETRA, price("99"), price("100"), price("99"), null, null);

        private static Sourced<BigDecimal> price(String value) {
            return Sourced.of(d(value), NOW, "Test", DataQuality.LIVE);
        }

        @Override public Optional<Instrument> instrument(String instrumentId) { return Optional.of(SHARE); }
        @Override public QuoteSnapshot quote(Listing listing) { return quote; }
        @Override public Subscription follow(Listing listing, Consumer<QuoteSnapshot> onQuote) { onQuote.accept(quote); return () -> { }; }
        @Override public Optional<Candles> candles(Listing listing, Instant since, Instant now) { return Optional.empty(); }
        @Override public Optional<List<Candle>> days(Listing listing, LocalDate from) { return Optional.empty(); }
        @Override public TradingCalendar calendar(String exchangeId) {
            return TradingCalendar.weekdays(ZoneId.of("Europe/Berlin"), LocalTime.of(9, 0), LocalTime.of(17, 30), null);
        }
        @Override public Optional<BigDecimal> perEuro(String currency) { return Optional.empty(); }
        @Override public FeeQuote fee(FeeRequest request) { return FeeQuote.unknown("", "Kein Tarif."); }
        @Override public String feeGroup(Instrument instrument) { return ""; }
        @Override public Optional<DerivativeTerms> terms(Instrument instrument) { return Optional.empty(); }
        @Override public Optional<Listing> underlying(DerivativeTerms product) { return Optional.empty(); }
        @Override public Optional<BigDecimal> payout(DerivativeTerms product, BigDecimal underlyingPrice) { return Optional.empty(); }
        @Override public List<Dividend> dividends(Instrument instrument, String currency, LocalDate after, LocalDate until) { return List.of(); }
    }
}
