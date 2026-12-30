package demo.ui.fx;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every way to an order in the whole program, written down. Real orders stay locked until the user releases them, so
 * this test reads the compiled classes of all modules and turns red when a class begins to call one of the methods
 * below that is not in the list. Then look at that class first: it has to go through the order desk, and nothing but a
 * window in which the user acts may give an order. {@code docs/domain/order-management.md} describes the locks.
 */
class OrderPathsTest {
    private static final String APPLICATION = "com.aresstack.aitrader.application.";
    private static final String BROKER = APPLICATION + "port.OrderTradingPort";
    private static final String PLAY_MONEY = BROKER + "$PlayMoney";
    private static final String DESK = "demo.ui.fx.OrderDesk";
    private static final String TBMX = "com.aresstack.aitrader.adapter.tbmx.";
    private static final String COMDIRECT = "com.aresstack.aitrader.adapter.comdirect.";
    private static final String[] BINDING = {"place", "change", "cancel", "confirmHeld"};

    private static CompiledProgram program;

    @BeforeAll static void read() throws Exception {
        program = CompiledProgram.read();
        assertTrue(program.size() > 2_000, "only " + program.size() + " classes were read");
        assertTrue(program.under(TBMX).contains("TbmxSnapshotClient"), "the connection to the bank was not read");
    }

    @Test void onlyTheOrderManagementTalksToABroker() {
        assertEquals(Set.of("ManageOrders", "BankOrdersOnly"), program.callers(BROKER, BINDING));
        // Behind play money there is no bank. The desk hands on what the user practises; an invented depot and an invented
        // practice account begin with a few orders of their own.
        Set<String> playMoney = program.kindsOf(PLAY_MONEY);
        assertEquals(Set.of("OrderDesk$PracticeOrders", "PracticeBroker", "DemoPractice", "DemoMode"), program.callers(playMoney, BINDING));
        Set<String> banks = new TreeSet<>(program.kindsOf(BROKER));
        banks.removeAll(playMoney);
        banks.remove(BROKER);
        assertTrue(banks.contains(TBMX + "TbmxOrderTradingPort"), banks.toString());
        assertEquals(Set.of(), program.callers(banks, BINDING), "a bank is called past the order management");
    }

    @Test void onlyTheOrderDeskConfirmsAndOnlyAnOrderFlowAsksIt() {
        assertEquals(Set.of("OrderDesk"), program.callers(APPLICATION + "trading.ManageOrders", "confirm", "confirmNotices"));
        assertEquals(Set.of("OrderFlow"), program.callers(DESK, "confirm", "confirmNotices"));
    }

    @Test void onlyWindowsInWhichTheUserActsGiveAnOrder() {
        // No tool of an advisor, nothing of the server for other programs, nothing that runs by itself.
        assertEquals(Set.of("OrderPreparationView", "OwnOrdersView", "PracticeLines", "OrderFlow"),
                program.callers("demo.ui.fx.OrderFlow", "place", "practise", "change", "cancel"));
    }

    @Test void onlyADeskWithoutABankIsOpen() {
        assertEquals(Set.of("OrderDesk"), program.callers(APPLICATION + "trading.TradingGate", "enable"));
        assertEquals(Set.of("AiTraderApplication"), program.callers(DESK, "simulated"));
        // The open desk takes no other broker, and none of these has a connection.
        assertEquals(Set.of("OrderTradingPort$PlayMoney", "PracticeBroker", "OrderDesk$PracticeOrders", "DemoOrderBroker", "SimulatedOrderBroker"),
                CompiledProgram.shorten(program.kindsOf(PLAY_MONEY)));
    }

    @Test void tradingAtAnOfferedPriceIsWiredNowhere() {
        String acceptance = APPLICATION + "port.QuoteAcceptancePort";
        String trading = APPLICATION + "livetrading.LiveTrading";
        assertEquals(Set.of("LiveTrading"), program.callers(program.kindsOf(acceptance), "requestApproval", "accept"));
        assertEquals(Set.of("LiveTradingView"), program.callers(trading, "requestApproval", "accept"));
        // Whoever puts LiveTrading together hands it the acceptance that refuses everything.
        assertEquals(Set.of("ComdirectConnection", "AiTraderApplication", "LiveTrading"), program.callers(trading, "<init>"));
        assertEquals(Set.of("ComdirectConnection", "AiTraderApplication", "LiveTrading"), program.callers(acceptance, "disabled"));
    }

    @Test void thereIsOneWayOutToTheBankAndItAsksTheLock() {
        assertEquals(Set.of("TbmxSnapshotClient"), program.callers("java.net.http.WebSocket", "sendText", "sendBinary"));
        assertEquals(Set.of("TbmxSnapshotClient"), program.callers(TBMX + "TbmxReadOnlyGuard", "requireReadOnlyMessage"));
        assertEquals(Set.of("TbmxOrderTradingPort", "TbmxLiveTradingPort"),
                program.callers(TBMX + "TbmxOrderTopics", "create", "change", "cancel", "confirm", "quoteRequest", "acceptQuote"));
    }

    @Test void nothingIsWrittenToThePagesOfTheBank() {
        Set<String> writing = new TreeSet<>(program.callers("java.net.http.HttpRequest$Builder", "POST", "PUT", "DELETE", "method"));
        writing.addAll(program.callers(Set.of("java.net.HttpURLConnection", "java.net.URLConnection"), "setRequestMethod", "setDoOutput"));
        Set<String> bank = new TreeSet<>(program.under(COMDIRECT));
        bank.addAll(program.under(TBMX));
        writing.retainAll(bank);
        assertEquals(Set.of(), writing);
        // The browser is used for the login and for reading; it presses the buttons of the login and "Ablehnen" of the cookies.
        Set<String> pressing = new TreeSet<>();
        for (String type : Set.of("Locator", "Page", "Frame", "ElementHandle", "Mouse", "Keyboard")) {
            pressing.addAll(program.callers("com.microsoft.playwright." + type, "click", "dblclick", "tap", "press", "down", "up", "check", "selectOption", "dispatchEvent"));
        }
        assertEquals(Set.of("ComdirectLoginForm", "CookieConsent", "PlaywrightBrowserBridge"), pressing);
    }
}
