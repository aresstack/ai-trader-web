package com.aresstack.aitrader.application.tools.data;

import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.plan.PlanModule;
import com.aresstack.aitrader.application.trading.plan.TradePlanStore;
import com.aresstack.aitrader.application.trading.plan.TradePlans;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.aresstack.aitrader.application.tools.data.SmallMarket.CAR;
import static com.aresstack.aitrader.application.tools.data.SmallMarket.CHIP;
import static com.aresstack.aitrader.application.tools.data.SmallMarket.INDEX;
import static com.aresstack.aitrader.application.tools.data.SmallMarket.WARRANT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An advisor and the user fill in a trade plan together; nothing of it can be bought or closed from here. */
class PlanToolsTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** A Wednesday, 16:30 in Berlin. */
    private static final Instant NOW = Instant.parse("2026-03-04T15:30:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, BERLIN);

    private final SmallMarket market = new SmallMarket(NOW);
    private final TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, CLOCK);
    private final TradingData data = TradingData.unavailable(TradingMode.DEMO, "Test");
    private final TradePlans plans = PlanModule.plans(environment, TradePlanStore.inMemory(), data);
    private PlanTools tools;

    @BeforeEach
    void aMarketWithPrices() {
        market.listed(CAR, "ETR", "Xetra", "EUR");
        market.priced(CAR, "ETR", "51.00", "50.00", "50.98", "51.02");
        market.listed(CHIP, "NYSE", "NYSE", "USD");
        market.priced(CHIP, "NYSE", "130.00", "128.00", "129.95", "130.05");
        market.listed(WARRANT, "STU", "Stuttgart", "EUR");
        market.priced(WARRANT, "STU", "1.20", "1.00", "1.19", "1.21");
        market.listed(INDEX, "IX", "Index", "PKT");
        market.priced(INDEX, "IX", "25000", "24900", "0", "0");
        tools = tools(data, CostPlanning.unavailable("Kein Tarif."));
    }

    private PlanTools tools(TradingData supply, CostPlanning costs) {
        ProductSituation call = market.callNow(LocalDate.of(2026, 3, 4));
        TradingDesk none = TradingDesk.unavailable();
        TradingDesk desk = new TradingDesk(environment, supply, costs, none.derivatives(), none.strategies(), plans, none.monitor(), none.history(), none.evaluation());
        return new PlanTools(market.securities(), market.overview(), market.preference(), desk, TraderProfile::standard, SmallMarket::rates, market::links,
                (Instrument asked) -> Optional.of(call).filter(situation -> situation.link().instrument().id().equals(asked.id())), CLOCK, BERLIN);
    }

    /** The same supply, but one of its answers is another one. */
    private static <T> T answering(Class<T> type, T otherwise, String method, Object answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, called, given) -> called.getName().equals(method) ? answer : called.invoke(otherwise, given)));
    }

    private String write(Object... given) {
        Map<String, Object> arguments = new HashMap<>();
        for (int i = 0; i < given.length; i += 2) arguments.put((String) given[i], given[i + 1]);
        return tools.write(ToolArguments.of(arguments));
    }

    private PlanVersion only() {
        assertEquals(1, plans.plans().size());
        return plans.plans().get(0).current();
    }

    @Test
    void aNewPlanKnowsHowManyPiecesItAllows() {
        String text = write("security", "DEMO85", "idea", "Neues Modell verkauft sich gut", "entry", 50, "stop", "47,00 €", "target", 58);
        // 100 euros may be lost, 20 of them go for fees: 26 pieces lose 78 euros down to the stop.
        assertTrue(text.startsWith("Plan angelegt. 26 Stück zu etwa 50,00 € kosten 1.300,00 €. Am Stopp gehen etwa 98,00 € verloren. "
                + "Am Ziel kommen etwa 188,00 € dazu, Gebühren angenommen."), text);
        assertTrue(text.contains("Einstieg 50,00 €, Stopp 47,00 €, Ziel 58,00 € (Stopp −6 %, Ziel +16 %, Chance 2,7 zu Risiko 1)"), text);
        assertTrue(text.contains("Kurs jetzt 51,00 € (Xetra): 2 % über dem Einstieg, 7,8 % über dem Stopp, 13,7 % bis zum Ziel"), text);
        assertEquals(0, new BigDecimal("26").compareTo(only().levels().orElseThrow().quantity()));
        assertEquals(Thesis.Origin.MACHINE_SUGGESTED, only().thesis().origin());
        assertEquals(ThesisState.ACTIVE, only().state());
    }

    @Test
    void aPlanStillWaitingForItsEntryHasNotRunIntoItsStop() {
        write("security", "DEMO85", "idea", "Ausbruch nach oben", "entry", 56, "stop", 52, "target", 65);
        assertTrue(tools.read("DEMO85").contains("Kurs jetzt 51,00 € (Xetra): 8,9 % unter dem Einstieg, am Stopp oder darunter\n"), tools.read("DEMO85"));
        AccountId depot = new AccountId("DEMO-DEPOT-1");
        PlanTools empty = tools(answering(TradingData.class, data, "account", new AccountState(depot, true, List.of(), TradeActivity.OrderState.CURRENT, List.of(), NOW, 1)),
                answering(CostPlanning.class, CostPlanning.unavailable(""), "holdings",
                        new Holdings(depot, "DEMO85", Holdings.Status.RECONCILED, BigDecimal.ZERO, BigDecimal.ZERO, NOW, "")));
        String text = empty.read("DEMO85");
        assertTrue(text.contains("8,9 % unter dem Einstieg; der Stopp gilt erst nach dem Kauf\n") && text.contains("Im Depot: noch nichts davon."), text);
    }

    @Test
    void theStakeMayBeTheLimit() {
        String text = write("security", "DEMO85", "idea", "Enger Stopp", "entry", 50, "stop", 49.9, "target", 52);
        assertTrue(text.contains("40 Stück zu etwa 50,00 € kosten 2.000,00 €."), text);
        assertTrue(text.contains("Mehr lässt der höchste Einsatz je Handel nicht zu."), text);
    }

    @Test
    void aForeignShareIsCountedInEuros() {
        String text = write("security", "DEMO10", "idea", "Rücksetzer kaufen", "entry", 130, "stop", 120, "target", 150);
        // 10 dollars are 8 euros: 80 euros allow ten pieces.
        assertTrue(text.contains("10 Stück zu etwa 130,00 $ kosten 1.040,00 €. Am Stopp gehen etwa 100,00 € verloren. Am Ziel kommen etwa 140,00 € dazu"), text);
        assertEquals("USD", only().levels().orElseThrow().currency());
    }

    @Test
    void aWarrantIsPlannedOnWhatMovesIt() {
        String text = write("security", "DEMO01", "idea", "Rücksetzer kaufen", "entry", 130, "stop", 120, "target", 150, "until", "2026-04-01");
        // At the stop on the last day one piece still brings 0.634 euros of the 1.21 it cost.
        assertTrue(text.contains("138 Stück zu etwa 1,21 € kosten 166,98 €. Am Stopp gehen etwa 99,49 € verloren. Am Ziel kommen etwa 107,51 € dazu"), text);
        assertTrue(text.contains("Kauf: 138 Stück Call Demo Chip 140 12/26 (WKN DEMO01)"), text);
        assertTrue(text.contains("Demo Chip Corp (WKN DEMO10)"), text);
        assertEquals("DEMO10", plans.plans().get(0).underlyingInstrument().wkn());
        assertEquals("DEMO01", only().product().orElseThrow().wkn());
        // Named by either of the two, it is the same plan.
        assertEquals(tools.read("DEMO01"), tools.read("Demo Chip"));
    }

    @Test
    void aWarrantOnSomethingElseIsRefused() {
        var wrong = assertThrows(IllegalArgumentException.class, () -> write("security", "DEMO85", "idea", "Falscher Schein", "product", "DEMO01"));
        assertTrue(wrong.getMessage().contains("bezieht sich auf Demo Chip Corp, nicht auf Demo Auto AG"), wrong.getMessage());
        wrong = assertThrows(IllegalArgumentException.class, () -> write("security", "DEMO85", "idea", "Gar kein Schein", "product", "DEMO10"));
        assertTrue(wrong.getMessage().contains("ist kein Schein"), wrong.getMessage());
        assertTrue(plans.plans().isEmpty());
    }

    @Test
    void anIndexNeedsAWarrant() {
        String text = write("security", "DEMO93", "idea", "Der Markt steigt", "entry", 25000, "stop", 24500, "target", 26000);
        assertTrue(text.contains("Die Stückzahl fehlt noch: Einen Index kann man nicht direkt kaufen, dafür braucht der Plan einen Schein."), text);
        assertTrue(text.contains("Einstieg 25.000,00 Punkte"), text);
        assertTrue(only().levels().orElseThrow().pieces().isEmpty());
    }

    @Test
    void theHistorySaysWhatChanged() {
        write("security", "DEMO85", "idea", "Neues Modell", "entry", 50, "stop", 47, "target", 58);
        String moved = write("plan", "DEMO85", "stop", 48);
        assertTrue(moved.contains("Plan geändert. 40 Stück"), moved);
        assertFalse(moved.contains("tiefer"), moved);
        assertEquals("Stopp von 47,00 € auf 48,00 €", only().reason());
        String lowered = write("plan", "Demo Auto", "stop", 46, "target", 60);
        assertEquals("Stopp von 48,00 € auf 46,00 €. Ziel von 58,00 € auf 60,00 €", only().reason());
        assertTrue(lowered.contains("Der Stopp liegt damit tiefer als vorher"), lowered);
        write("plan", "DEMO85", "max_loss", 50);
        assertEquals("Höchster Verlust 50,00 €", only().reason());
        write("plan", "DEMO85", "wrong_if", "Das Modell wird zurückgerufen", "against", "Teure Aktie; schwacher Markt");
        assertEquals("Ergänzt: was die Idee widerlegt, Gegenargumente", only().reason());
        assertEquals(List.of("Teure Aktie", "schwacher Markt"), only().thesis().counterArguments());
        assertTrue(write("plan", "DEMO85", "stop", 46).startsWith("Nichts geändert"));
    }

    @Test
    void piecesTheUserNamesStayAndTheMoneyIsTold() {
        write("security", "DEMO85", "idea", "Neues Modell", "entry", 50, "stop", 47, "target", 58);
        String text = write("plan", "DEMO85", "quantity", 60);
        assertTrue(text.contains("60 Stück zu etwa 50,00 € kosten 3.000,00 €. Am Stopp gehen etwa 200,00 € verloren, mehr als die 100,00 €, die dieser Handel kosten darf."), text);
        assertEquals("60 Stück", only().reason());
        assertEquals(0, new BigDecimal("60").compareTo(only().levels().orElseThrow().quantity()));
    }

    @Test
    void whatTheUserWroteIsReplacedOnlyWithAReason() {
        write("security", "DEMO85", "idea", "Neues Modell", "wrong_if", "Rückruf");
        var refused = assertThrows(IllegalArgumentException.class, () -> write("plan", "DEMO85", "idea", "Etwas anderes", "wrong_if", "Anderes"));
        assertTrue(refused.getMessage().contains("die Idee, was sie widerlegt") && refused.getMessage().contains("reason"), refused.getMessage());
        write("plan", "DEMO85", "idea", "Etwas anderes", "reason", "Neue Meldung");
        assertEquals("Etwas anderes", only().thesis().event());
        assertEquals("Neue Meldung", only().reason());
        assertEquals("Rückruf", only().thesis().invalidation());
    }

    @Test
    void aSecurityGetsASecondPlanOnlyWhenThatIsMeant() {
        write("security", "DEMO85", "idea", "Neues Modell");
        String text = write("security", "Demo Auto AG", "idea", "Noch eine Idee");
        assertTrue(text.startsWith("Dazu läuft schon ein Plan: Demo Auto AG (WKN DEMO85) · „Neues Modell“"), text);
        assertEquals(1, plans.plans().size());
        write("security", "DEMO85", "idea", "Noch eine Idee", "another", true);
        assertEquals(2, plans.plans().size());
        assertTrue(tools.read("DEMO85").contains("es gibt noch einen Plan dazu"), tools.read("DEMO85"));
    }

    @Test
    void onlyTheUserClosesAPlanAndAClosedOneStaysAsItWas() {
        write("security", "DEMO85", "idea", "Neues Modell");
        DeskToolbox toolbox = new DeskToolbox();
        tools.register(toolbox);
        assertTrue(toolbox.find("plan_write").orElseThrow().parameters().stream().map(DeskTool.Parameter::name).noneMatch(name -> name.contains("state") || name.contains("order")));
        TradePlan plan = plans.plans().get(0);
        plans.revise(plan.id(), PlanChange.state(ThesisState.REFUTED), "Rückruf");
        assertTrue(write("plan", "DEMO85", "stop", 40).contains("Schreib einen neuen, der alte bleibt, wie er war."));
        assertTrue(tools.list().startsWith("Kein laufender Plan.\nNicht mehr aktiv:\n- Demo Auto AG"), tools.list());
        assertTrue(write("security", "DEMO85", "idea", "Neuer Versuch").startsWith("Plan angelegt."));
    }

    @Test
    void thePricesBelongTogether() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> write("security", "DEMO85", "idea", "Halb", "entry", 50)).getMessage().contains("stop und target"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> write("security", "DEMO85", "idea", "Falsch herum", "entry", 50, "stop", 55, "target", 60))
                .getMessage().contains("Der Stopp muss unter dem Einstieg liegen."));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> write("security", "DEMO85", "idea", "Gestern", "until", "2026-03-03")).getMessage().contains("Zukunft"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> write("idea", "Ohne Aktie")).getMessage().contains("security"));
        assertTrue(plans.plans().isEmpty(), "Nothing half finished is kept");
    }

    @Test
    void aPlanIsReadableWithoutAConnection() {
        write("security", "DEMO85", "idea", "Neues Modell", "entry", 50, "stop", 47, "target", 58);
        market.offline = new IllegalStateException("Nicht angemeldet.");
        String text = tools.read("DEMO85");
        assertTrue(text.contains("Idee: Neues Modell") && text.contains("Einstieg 50,00 €"), text);
        String number = text.lines().findFirst().orElseThrow().replaceFirst(".*Nummer ", "");
        assertEquals(text, tools.read(number));
        assertEquals("Zu „Unbekannt“ gibt es keinen Plan. Pläne gibt es zu: Demo Auto AG.", tools.read("Unbekannt"));
    }

    @Test
    void withoutAnyPlanItSaysSo() {
        assertEquals("Es gibt noch keinen Handelsplan.", tools.list());
        assertEquals("Es gibt noch keinen Handelsplan.", tools.read("DEMO85"));
    }
}
