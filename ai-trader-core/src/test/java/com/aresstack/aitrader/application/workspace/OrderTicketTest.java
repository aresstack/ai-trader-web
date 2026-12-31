package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.InstrumentSelected;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.OrderDraftPrepared;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static com.aresstack.aitrader.application.workspace.ColourGroup.YELLOW;
import static org.junit.jupiter.api.Assertions.*;

/** An order prepared in another window reaches the ticket whatever its chain is, and never beside another instrument. */
class OrderTicketTest {
    private static final BigDecimal PIECES = new BigDecimal("30"), LIMIT = new BigDecimal("12.50");

    private final Instrument sap = instrument("DE0007164600", "SAP SE", "SAP");
    private final Instrument eon = instrument("DE000ENAG999", "E.ON SE", "EOAN");
    private final Instrument bmw = instrument("DE0005190003", "BMW AG", "BMW");
    private final AtomicReference<PerspectiveSet> saved = new AtomicReference<>(PerspectiveSet.empty());
    private final List<WorkspaceEvent> events = new ArrayList<>();
    /** What happens while the venues of an instrument are being fetched, once. */
    private Runnable meanwhile = () -> { };
    private Perspectives perspectives;
    private WorkspaceCommandBus bus;

    private static Instrument instrument(String isin, String name, String symbol) {
        return new Instrument(isin, name, "", "", isin, symbol + "00", null, List.of("ETR", "FRA"), symbol, "Aktie");
    }

    private static Listing at(Instrument instrument, String venue) {
        return new Listing(new ListingId(instrument.id() + "." + venue), instrument.id(), venue, venue, "EUR", null);
    }

    @BeforeEach void start() {
        perspectives = new Perspectives(new WorkspaceStore() {
            @Override public PerspectiveSet load() { return saved.get(); }
            @Override public void save(PerspectiveSet set) { saved.set(set); }
        });
        perspectives.load();
        MarketOverview overview = new MarketOverview(query -> List.of(sap, eon, bmw).stream()
                .filter(instrument -> instrument.id().equals(query) || instrument.wkn().equals(query)).toList(), instrument -> {
            Runnable now = meanwhile;
            meanwhile = () -> { };
            now.run();
            return List.of(at(instrument, "ETR"), at(instrument, "FRA"));
        }, null, listing -> null, List::of);
        bus = new WorkspaceCommandBus(perspectives, overview, null, null, null, Runnable::run);
        bus.connectionChanged(ConnectionState.CONNECTED);
        bus.workspace().observe(events::add);
    }

    @AfterEach void stop() {
        perspectives.close();
    }

    private CommandResult run(WorkspaceCommand command) {
        CommandResult result = bus.execute(command).join();
        assertTrue(result.ok(), result.message());
        return result;
    }

    private WorkspaceState state() {
        return bus.workspace().state();
    }

    private PanelState ticket() {
        return state().panelOfKind(PanelKind.ORDER).orElseThrow();
    }

    private String shown(String panelId) {
        return state().selectionOf(panelId).map(selection -> selection.instrument().symbol()).orElse("-");
    }

    private String side(PanelKind kind) {
        String id = state().panelOfKind(kind).orElseThrow().panelId();
        run(new ShowTool(id, true));
        return id;
    }

    /** The only order that has reached the ticket since the last look; the ticket was told of its instrument before. */
    private OrderDraftPrepared filled() {
        List<OrderDraftPrepared> orders = events.stream().filter(OrderDraftPrepared.class::isInstance).map(OrderDraftPrepared.class::cast).toList();
        assertEquals(1, orders.size(), orders.toString());
        OrderDraftPrepared order = orders.getFirst();
        Instrument told = events.subList(0, events.indexOf(order)).stream().filter(InstrumentSelected.class::isInstance).map(InstrumentSelected.class::cast)
                .filter(selected -> selected.group().equals(ticket().selectionGroup())).reduce((before, after) -> after).orElseThrow().selection().instrument();
        assertEquals(told, order.selection().instrument());
        events.clear();
        return order;
    }

    @Test void theTicketAndTheWindowsLinkedWithItTurnToTheInstrument() {
        String company = side(PanelKind.COMPANY);
        run(SelectInstrument.of("A", sap, null));
        run(new ShowTool(ticket().panelId(), false));
        CommandResult result = run(PrepareOrder.of(eon, at(eon, "FRA")).with(OrderDraft.Side.SELL, OrderDraft.Type.LIMIT, PIECES, LIMIT));
        assertEquals(ticket().panelId(), result.reference());
        assertTrue(state().isToolOpen(PanelKind.ORDER));
        assertTrue(ticket().followsFocus());
        assertEquals("EOAN", shown(ticket().panelId()));
        assertEquals("EOAN", shown(company));
        OrderDraftPrepared order = filled();
        assertEquals(at(eon, "FRA"), order.selection().listing());
        assertEquals(List.of(OrderDraft.Side.SELL, OrderDraft.Type.LIMIT, PIECES, LIMIT), List.of(order.side(), order.type(), order.quantity(), order.limit()));

        run(PrepareOrder.byId("BMW00"));
        assertEquals("BMW", shown(ticket().panelId()), "found by its number");
        assertNull(filled().quantity(), "and nothing is filled in");
    }

    @Test void oneThatWasClosedComesBackLinked() {
        run(new ClosePanel(ticket().panelId()));
        assertTrue(state().panelOfKind(PanelKind.ORDER).isEmpty());
        run(PrepareOrder.of(eon, null));
        assertTrue(ticket().followsFocus());
        assertEquals("EOAN", shown(ticket().panelId()));
        assertEquals(at(eon, "ETR"), filled().selection().listing(), "at the usual venue");
    }

    @Test void anUnlinkedTicketTakesTheInstrumentAndStaysUnlinked() {
        String company = side(PanelKind.COMPANY);
        run(AssignInstrument.of(ticket().panelId(), sap, null));
        run(SelectInstrument.of("A", bmw, null));
        assertEquals("SAP", shown(ticket().panelId()), "it does not follow a list");
        assertEquals("BMW", shown(company));
        run(new ShowTool(ticket().panelId(), false));
        events.clear();

        run(PrepareOrder.of(eon, at(eon, "FRA")).with(OrderDraft.Side.BUY, null, PIECES, null));
        assertFalse(ticket().linked());
        assertEquals("EOAN", shown(ticket().panelId()));
        assertEquals("EOAN", shown(company), "it leads the linked ones like every window the user works in");
        OrderDraftPrepared order = filled();
        assertEquals(at(eon, "FRA"), order.selection().listing());
        assertEquals(PIECES, order.quantity());
        assertEquals("BMW", state().selection("A").orElseThrow().instrument().symbol(), "nothing was picked in a list");

        perspectives.saveNow();
        start();
        assertFalse(ticket().linked(), "also after a restart");
        assertEquals("EOAN", shown(ticket().panelId()));
    }

    @Test void aTicketWithAColourTakesItsColourAlong() {
        String chart = run(OpenInstrumentPanel.of(PanelKind.CHART, sap, null)).reference();
        run(new LinkPanel(chart, YELLOW.id()));
        run(new LinkPanel(ticket().panelId(), YELLOW.id()));
        assertEquals("SAP", shown(ticket().panelId()));
        events.clear();
        run(PrepareOrder.of(eon, null).with(null, null, PIECES, null));
        assertEquals("EOAN", shown(ticket().panelId()));
        assertEquals("EOAN", shown(chart));
        assertEquals(PIECES, filled().quantity());
    }

    @Test void whatIsMeantForOneInstrumentNeverReachesAnother() {
        run(SelectInstrument.of("A", sap, null));
        events.clear();
        meanwhile = () -> run(SelectInstrument.of("A", bmw, at(bmw, "ETR")));
        run(PrepareOrder.of(eon, null).with(OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, PIECES, LIMIT));
        assertEquals("BMW", shown(ticket().panelId()), "the user picked it while the venues were looked up");
        assertTrue(events.stream().noneMatch(OrderDraftPrepared.class::isInstance));

        run(AssignInstrument.of(ticket().panelId(), sap, null));
        events.clear();
        meanwhile = () -> run(AssignInstrument.of(ticket().panelId(), bmw, at(bmw, "ETR")));
        run(PrepareOrder.of(eon, null).with(OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, PIECES, LIMIT));
        assertEquals("BMW", shown(ticket().panelId()), "the same in an unlinked one");
        assertTrue(events.stream().noneMatch(OrderDraftPrepared.class::isInstance));
    }

    @Test void anUnknownInstrumentOpensNoTicket() {
        run(SelectInstrument.of("A", sap, null));
        run(new ShowTool(ticket().panelId(), false));
        CommandResult result = bus.execute(PrepareOrder.byId("UNKNOWN").with(OrderDraft.Side.SELL, null, PIECES, null)).join();
        assertFalse(result.ok());
        assertEquals("Wertpapier nicht gefunden: UNKNOWN", result.message());
        assertFalse(state().isToolOpen(PanelKind.ORDER));
        assertEquals("SAP", shown(ticket().panelId()));
        assertTrue(events.stream().noneMatch(OrderDraftPrepared.class::isInstance));
        assertThrows(IllegalArgumentException.class, () -> PrepareOrder.of(null, null));
    }
}
