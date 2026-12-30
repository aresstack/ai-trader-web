package demo.ui.fx;

import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.OrderTradingPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticeMarket;
import com.aresstack.aitrader.application.practice.PracticeStore;
import com.aresstack.aitrader.application.trading.OrderPreview;
import com.aresstack.aitrader.application.trading.OrderSubmission;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.practice.PracticeSettings;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The order desk as a real connection builds it: the bank's counter is locked, the practice accounts have
 * their own. No order of the windows, whatever it does and whenever the depot is changed, touches the bank.
 */
class PracticeOrderSafetyTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-02T09:30:00Z"), ZoneOffset.UTC);
    private static final AccountId REAL = new AccountId("DEMO-DEPOT-1");
    private static final Listing XETRA = new Listing(new ListingId("DEMO-A.XETRA"), "DEMO-A", "XETRA", "Demo Xetra", "EUR", BigDecimal.ONE);
    private static final String LOCKED = "Orderaufgabe gesperrt";

    /** Every method of the bank's order connection, reading included, is written down here. */
    private final List<String> bankAsked = new ArrayList<>();
    private final OrderTradingPort bank = (OrderTradingPort) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {OrderTradingPort.class}, (proxy, method, arguments) -> {
                bankAsked.add(method.getName());
                throw new AssertionError("The bank was asked: " + method.getName());
            });
    private final PracticeBroker practice = new PracticeBroker(PracticeStore.inMemory(), CLOCK, Runnable::run);
    private final AccountId account = practice.accounts().getFirst();
    private final List<String> reports = new ArrayList<>();
    private final List<String> asked = new ArrayList<>();
    private AccountId chosen = account;
    private Runnable whileAsking = () -> { };
    private OrderDesk desk;

    @BeforeEach void open() {
        practice.attach(new Prices());
        desk = OrderDesk.locked(OrderCostPort.unavailable("Test"), bank, () -> chosen, CLOCK, LOCKED).withPractice(practice, CLOCK);
    }

    private OrderFlow flow() {
        return new OrderFlow(desk, new OrderFlow.Asker() {
            @Override public boolean confirm(String title, String text) {
                asked.add(title + "\n" + text);
                whileAsking.run();
                return true;
            }

            @Override public Optional<OrderChange> change(BrokerOrder order) {
                return Optional.of(new OrderChange(null, new BigDecimal("91"), null, null));
            }
        }, Runnable::run, Runnable::run, reports::add);
    }

    private static OrderDraft buy(OrderDraft.Type type, String limit) {
        return OrderDraft.builder(XETRA, OrderDraft.Side.BUY, type, new BigDecimal("10")).limit(limit == null ? null : new BigDecimal(limit)).build();
    }

    @Test void placingChangingAndCancellingInPracticeNeverReachesTheBank() {
        flow().practise(buy(OrderDraft.Type.MARKET, null), null, "", "Demo Aktie");
        assertEquals(OrderLifecycleStatus.FILLED, practice.orders(account).getFirst().status());
        flow().practise(buy(OrderDraft.Type.LIMIT, "90"), null, "", "Demo Aktie");
        BrokerOrder waiting = practice.orders(account).getLast();
        assertEquals(OrderLifecycleStatus.ACTIVE, waiting.status());
        flow().change(waiting);
        assertEquals(0, new BigDecimal("91").compareTo(practice.order(account, waiting.id()).orElseThrow().limit()));
        flow().cancel(waiting);
        assertEquals(OrderLifecycleStatus.CANCELED, practice.order(account, waiting.id()).orElseThrow().status());
        assertEquals(List.of(), bankAsked);
    }

    @Test void severalAreCancelledWithOneQuestionAndOnlyInPractice() {
        flow().practise(buy(OrderDraft.Type.LIMIT, "90"), null, "", "Demo Aktie");
        flow().practise(buy(OrderDraft.Type.LIMIT, "80"), null, "", "Demo Aktie");
        List<BrokerOrder> waiting = practice.orders(account);
        asked.clear();
        chosen = REAL;
        flow().cancelAll(waiting);
        assertEquals(LOCKED, reports.getLast());
        assertEquals(List.of(), asked);
        chosen = account;
        // The depot is changed while the question is open: nothing happens anywhere.
        whileAsking = () -> chosen = REAL;
        flow().cancelAll(waiting);
        assertTrue(practice.orders(account).stream().allMatch(order -> order.status() == OrderLifecycleStatus.ACTIVE));
        whileAsking = () -> { };
        chosen = account;
        asked.clear();
        flow().cancelAll(waiting);
        assertEquals(1, asked.size());
        assertEquals("2 Orders gestrichen.", reports.getLast());
        assertTrue(practice.orders(account).stream().allMatch(order -> order.status() == OrderLifecycleStatus.CANCELED));
        assertEquals(List.of(), bankAsked);
    }

    @Test void theRealDepotIsLockedTheMomentItIsChosen() {
        assertTrue(desk.open());
        chosen = REAL;
        assertFalse(desk.open());
        assertEquals(LOCKED, desk.lockReason());
        flow().place(buy(OrderDraft.Type.MARKET, null), null, List.of(), "Entwurf");
        flow().practise(buy(OrderDraft.Type.MARKET, null), null, "", "Demo Aktie");
        assertEquals(List.of(LOCKED, LOCKED), reports);
        assertEquals(List.of(), asked);
        assertTrue(practice.orders(account).isEmpty());
        assertEquals(List.of(), bankAsked);
    }

    @Test void withoutAQuestionBeforeSendingTheRealDepotStaysLockedJustTheSame() {
        practice.settings(PracticeSettings.USUAL.confirming(PracticeSettings.Confirmation.OFF));
        assertEquals(PracticeSettings.Confirmation.OFF, desk.confirmation());
        chosen = REAL;
        assertEquals(PracticeSettings.Confirmation.ONE_CLICK, desk.confirmation(), "the setting is for practice only");
        flow().place(buy(OrderDraft.Type.MARKET, null), null, List.of(), "Entwurf");
        assertEquals(List.of(LOCKED), reports);
        assertEquals(List.of(), bankAsked);
    }

    @Test void changingTheDepotWhileTheQuestionIsOpenSendsNothingAnywhere() {
        whileAsking = () -> chosen = REAL;
        flow().practise(buy(OrderDraft.Type.MARKET, null), null, "", "Demo Aktie");
        assertEquals(1, asked.size());
        assertTrue(practice.orders(account).isEmpty());
        assertEquals(List.of(), bankAsked);
        assertTrue(reports.getLast().contains("Depot wurde inzwischen gewechselt"), reports.toString());
    }

    @Test void anOrderPreparedForTheRealDepotIsRefusedEvenWhilePractising() {
        OrderPreview prepared = desk.previewPlace(REAL, buy(OrderDraft.Type.MARKET, null), null, "", null, List.of());
        OrderSubmission elsewhere = desk.confirm(prepared);
        assertEquals(OrderSubmission.Outcome.REJECTED, elsewhere.outcome());
        chosen = REAL;
        assertEquals(OrderSubmission.Reason.READ_ONLY, desk.confirm(prepared).reason());
        assertTrue(practice.orders(account).isEmpty());
        assertEquals(List.of(), bankAsked);
    }

    /** One share at 99.90 to 100, open all day. */
    private static final class Prices implements PracticeMarket {
        @Override public Optional<Instrument> instrument(String instrumentId) {
            return Optional.of(new Instrument("DEMO-A", "Demo Aktie", "", "EUR", "", "DEMO0A", BigDecimal.ONE, List.of("XETRA"), "", "Aktie"));
        }

        @Override public QuoteSnapshot quote(Listing listing) {
            return new QuoteSnapshot(listing, price("99.90"), price("100"), price("99.95"), null, null);
        }

        private static Sourced<BigDecimal> price(String value) {
            return Sourced.of(new BigDecimal(value), CLOCK.instant(), "Test", DataQuality.LIVE);
        }

        @Override public Subscription follow(Listing listing, Consumer<QuoteSnapshot> onQuote) {
            onQuote.accept(quote(listing));
            return () -> { };
        }

        @Override public Optional<Candles> candles(Listing listing, Instant since, Instant now) { return Optional.empty(); }
        @Override public Optional<List<Candle>> days(Listing listing, LocalDate from) { return Optional.empty(); }
        @Override public TradingCalendar calendar(String exchangeId) {
            return TradingCalendar.weekdays(ZoneId.of("Europe/Berlin"), LocalTime.of(8, 0), LocalTime.of(22, 0), null);
        }
        @Override public Optional<BigDecimal> perEuro(String currency) { return Optional.of(BigDecimal.ONE); }
        @Override public FeeQuote fee(FeeRequest request) { return FeeQuote.unknown("", "Kein Tarif."); }
        @Override public String feeGroup(Instrument instrument) { return ""; }
        @Override public Optional<Product> product(Instrument instrument) { return Optional.empty(); }
        @Override public Optional<BigDecimal> payout(DerivativeTerms terms, BigDecimal underlyingPrice, LocalDate day) { return Optional.empty(); }
        @Override public List<Dividend> dividends(Instrument instrument, String currency, LocalDate after, LocalDate until) { return List.of(); }
    }
}
