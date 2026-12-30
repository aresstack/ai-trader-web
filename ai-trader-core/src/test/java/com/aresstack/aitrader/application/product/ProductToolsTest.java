package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductWatch.Depot;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.tools.data.NamedSecurities;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Fit;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

import static com.aresstack.aitrader.application.product.ProductWorld.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * What the advisors read of the user's products. The day is March 2, the share stands at 100 dollars; the warrant with its
 * strike at 110 brings two euros and ends on June 19. A dollar of the share is ten cents of the warrant.
 */
class ProductToolsTest {
    private static final Instrument TURBO = product("DEMO-T", "Demo Turbo", "DEMOT1");

    private final ProductWorld world = new ProductWorld();
    private final DeskToolbox toolbox = new DeskToolbox();
    private final List<String> cards = new ArrayList<>();
    private List<Holdings.Held> practised = List.of();
    private List<FittingProduct> found = List.of();
    private String nothing = "";
    private UpcomingEvents events = UpcomingEvents.none();

    ProductToolsTest() {
        world.tradedNow();
        world.quotes.put("STU", quote(WARRANT_VENUE, "2.00", "2.02", null, DataQuality.LIVE, NOW));
        value("DEMO-W");
        MarketOverview market = new MarketOverview(query -> List.of(WARRANT, TURBO, SHARE).stream()
                .filter(one -> one.name().equalsIgnoreCase(query) || one.wkn().equalsIgnoreCase(query)).toList(), instrument -> List.of(), null, null, List::of);
        FittingProducts search = (request, listener) -> {
            listener.accept(result(request, FittingProducts.State.DONE, nothing, found.toArray(FittingProduct[]::new)));
            return () -> { };
        };
        CostPlanning costs = (CostPlanning) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {CostPlanning.class},
                (proxy, method, arguments) -> FeeQuote.estimated(Money.eur("5.00"), "1", "rule"));
        var environment = world.environment(Clock.fixed(NOW, ZoneOffset.UTC));
        ProductSituations situations = world.situations();
        Holdings practice = new Holdings() {
            @Override public List<Held> all() { return practised; }
            @Override public Optional<String> account() { return Optional.of("practice"); }
            @Override public Subscription onChange(Runnable listener) { return () -> { }; }
        };
        NamedSecurities securities = new NamedSecurities(market, new SecurityLookup(List.of(), null));
        new ProductTools(() -> securities, world.service, situations,
                new ProductSuccessors(() -> Optional.of(search), situations, world.analysis, costs, environment),
                () -> List.of(new Depot("", Holdings.of(world.data)), new Depot("Übung", practice)), () -> events,
                (product, successors) -> cards.add(product.name() + (successors ? " mit Nachfolgern" : "")), environment).register(toolbox);
    }

    private void value(String id) {
        world.curves.put(world.links.get(id).instrument().wkn(), straight(world.links.get(id).terms().orElseThrow()));
    }

    /** A second product on the same share: it ends at 90 dollars, for good. */
    private void turbo() {
        world.links.put("DEMO-T", link(TURBO, terms(TURBO, ProductType.TURBO_LONG, "90", "90", null)));
        value("DEMO-T");
    }

    private String call(String tool, Object... arguments) throws Exception {
        Map<String, Object> given = new LinkedHashMap<>();
        for (int i = 0; i < arguments.length; i += 2) given.put((String) arguments[i], arguments[i + 1]);
        return ((DeskToolResult.Text) toolbox.find(tool).orElseThrow().call(given)).text();
    }

    private static Holdings.Held held(Instrument product, String pieces, String cost) {
        return new Holdings.Held(InstrumentRef.of(product), new Holding(new BigDecimal(pieces), Optional.of(new BigDecimal(cost))));
    }

    private static void says(String text, String... parts) {
        for (String part : parts) assertTrue(text.contains(part), () -> "missing: " + part + "\n\n" + text);
    }

    private static void keepsQuietAbout(String text, String... parts) {
        for (String part : parts) assertFalse(text.contains(part), () -> "not expected: " + part + "\n\n" + text);
    }

    private String refused(String tool, Object... arguments) {
        return assertThrows(IllegalArgumentException.class, () -> call(tool, arguments)).getMessage();
    }

    // ── How it stands ───────────────────────────────────────────

    @Test void oneProductIsToldInFull() throws Exception {
        world.holds("DEMO-W", "300", "1.60");
        practised = List.of(held(WARRANT, "50", "2.20"));
        String text = call("product_read", "security", "DEMOW1");
        says(text, "Demo Call (WKN DEMOW1)\nCall auf Demo Corp, Basispreis 110,00 $, läuft bis 19.06.2026\nDahinter: Demo Corp (WKN DEMOA1), 100,00 $\n",
                "\nIm Depot 300 Stück, gekauft zu 1,60 €, jetzt 600,00 € wert, +120,00 € (+25 %)\nIm Depot „Übung“ (Spielgeld) 50 Stück, gekauft zu 2,20 €, jetzt 100,00 € wert, −10,00 € (−9,1 %)\n",
                "\nDie Aktie muss bis 19. Juni noch 26 % steigen, damit du im Plus bist.\n", "Gewinnschwelle 126,00 $ (+26 %)", "noch 109 Tage",
                "\n- −5 %, 95,00 $: heute 450,00 €, am 16. März 450,00 €, am letzten Tag, dem 19. Juni, 0,00 €\n", "Kurse von 09:29 Uhr.");
        keepsQuietAbout(text, "product_switch", "Mehr lässt sich");
        assertEquals(List.of(), cards, "nobody asked for the card");
    }

    @Test void withoutANameEveryProductTheUserHoldsIsTold() throws Exception {
        turbo();
        world.holds("DEMO-A", "10", "90");
        world.holds("DEMO-W", "300", "1.60");
        practised = List.of(held(TURBO, "100", "0.90"));
        String text = call("product_read");
        says(text, "2 Scheine und Zertifikate des Nutzers:\n- Demo Call (WKN DEMOW1), Call auf Demo Corp, Basispreis 110,00 $, läuft bis 19.06.2026; im Depot 300 Stück",
                "\n- Demo Turbo (WKN DEMOT1), Turbo Long auf Demo Corp, Knock-out bei 90,00 $, läuft ohne Ende; im Depot „Übung“ (Spielgeld) 100 Stück");
        assertEquals(text, call("product_read", "security", "Demo Corp"), "the share stands for all products on it");
        says(call("product_read", "security", "turbo"), "Demo Turbo (WKN DEMOT1)\n");
    }

    @Test void whatRunsOutAndWhatMayHappenBeforeIsSaid() throws Exception {
        world.links.put("DEMO-W", link(WARRANT, terms(WARRANT, ProductType.CLASSIC_CALL, "110", null, LocalDate.of(2026, 3, 20))));
        value("DEMO-W");
        world.holds("DEMO-W", "300", "1.60");
        reports(LocalDate.of(2026, 3, 12), null);
        says(call("product_read"), "\nVor dem letzten Tag: Quartalszahlen am 12. März.\n", "product_switch");
        reports(LocalDate.of(2026, 3, 27), null);
        keepsQuietAbout(call("product_read"), "Quartalszahlen");
    }

    @Test void theNextFiguresAreToldWithWhatTheyDoToThePrice() throws Exception {
        world.holds("DEMO-W", "300", "1.60");
        world.curves.put("DEMOW1", melting(world.links.get("DEMO-W").terms().orElseThrow(), 0.005));
        world.quotes.put("STU", quote(WARRANT_VENUE, "1.00", "1.02", null, DataQuality.LIVE, NOW));
        reports(LocalDate.of(2026, 3, 12), 6.0);
        says(call("product_read"), "\nVor dem letzten Tag: Quartalszahlen am 12. März. Ein Verkauf bringt jetzt 300 €, danach bei +6 % etwa 303 €, ohne Bewegung etwa 285 €, "
                + "bei −6 % etwa 267 €. Erst wenn die Aktie danach um etwa 5 % steigt, ist der Schein mehr wert als jetzt.\n");
    }

    @Test void whatTheUserDoesNotHoldHasAPriceInstead() throws Exception {
        says(call("product_read", "security", "Demo Call"), "\nNicht im Depot, ein Stück kostet 2,02 € und bringt 2,00 €\n", "Gewinnschwelle");
        assertEquals("Im Depot liegt kein Schein und kein Zertifikat. Nenn bei security ein Papier.", call("product_read"));
        assertEquals("Auf Demo Corp (WKN DEMOA1) hält der Nutzer keinen Schein und kein Zertifikat. Schon angesehen hat er: Call 110,00 $, bis 19.06.2026 (DEMOW1).",
                call("product_read", "security", "DEMOA1"));
        says(call("product_read", "security", "Gibt es nicht"), "„Gibt es nicht“: ");
    }

    @Test void anUnknownUnderlyingIsNotGuessed() throws Exception {
        world.links.put("DEMO-W", ProductLink.searching(WARRANT).withTerms(terms(WARRANT, ProductType.CLASSIC_CALL, "110", null, LocalDate.of(2026, 6, 19)), Optional.empty(), NOW).between(List.of(SHARE, product("DEMO-B", "Demo Bank", ""))));
        world.holds("DEMO-W", "300", "1.60");
        String text = call("product_read");
        says(text, "steht nicht fest. In Frage kommen Demo Corp, Demo Bank; der Nutzer wählt es");
        says(call("product_what_if", "change_percent", -5), "steht nicht fest");
        says(call("product_switch"), "steht nicht fest");
    }

    @Test void withoutAPriceWhatIsMissingIsSaid() throws Exception {
        world.quotes.clear();
        world.holds("DEMO-W", "300", "1.60");
        says(call("product_read"), "Im Depot 300 Stück, gekauft zu 1,60 €\n", "Mehr lässt sich gerade nicht sagen: ");
        says(call("product_what_if", "change_percent", -5), "Das lässt sich gerade nicht ausrechnen: ");
    }

    @Test void whatNobodyBuysIsNotWorthWhatItCosts() throws Exception {
        world.quotes.put("STU", quote(WARRANT_VENUE, null, "2.02", null, DataQuality.LIVE, NOW));
        world.holds("DEMO-W", "300", "1.60");
        String text = call("product_read");
        says(text, "Im Depot 300 Stück, gekauft zu 1,60 €, gerade ohne Geldkurs, also ohne Käufer\n");
        keepsQuietAbout(text, "606,00", "wert,");
        says(call("product_switch"), "Verkaufen: geht gerade nicht, es gibt keinen Geldkurs, also keinen Käufer.");
        world.quotes.clear();
        says(call("product_switch"), "Verkaufen: geht gerade nicht, es gibt keinen Kurs.");
    }

    // ── What if ─────────────────────────────────────────────────

    @Test void aMoveIsToldForOnePieceForTheHoldingAndAgainstThePurchase() throws Exception {
        world.holds("DEMO-W", "300", "1.60");
        String text = call("product_what_if", "change_percent", -5);
        says(text, "\nKurs der Aktie 95,00 $ statt 100,00 $ (−5,0 %). Ein Verkauf bringt dann\n",
                "\n- heute 1,50 € je Stück, 450,00 € für 300 Stück, −25 % gegenüber jetzt, −30,00 € (−6,3 %) gegenüber deinem Kauf\n",
                "\n- am letzten Tag, dem 19. Juni, 0,00 € je Stück, 0,00 € für 300 Stück, −100 % gegenüber jetzt, −480,00 € (−100 %) gegenüber deinem Kauf\n");
        assertEquals(text, call("product_what_if", "price", 95));
        says(call("product_what_if", "price", 95, "day", "2026-04-01"), "Ein Verkauf bringt dann\n- am 1. April 1,50 € je Stück");
        says(call("product_what_if", "price", 120, "day", "2026-12-24"), "Ein Verkauf bringt dann\n- am letzten Tag, dem 19. Juni, 1,00 € je Stück");
        says(call("product_what_if"), "\n- +10 %, 110,00 $: heute 900,00 €");
        says(call("product_what_if", "change_percent", -99.9999999), "\nKurs der Aktie 0,0001 $ statt 100,00 $");
    }

    @Test void theOtherWayRoundThePriceOfTheShareIsLookedFor() throws Exception {
        says(call("product_what_if", "security", "Demo Call", "product_price", "2,50"), "\nDer Schein bringt 2,50 € je Stück, wenn die Aktie so steht\n- heute bei 105,00 $ (+5,0 % von jetzt)\n",
                "\n- am letzten Tag, dem 19. Juni, bei 135,00 $ (+35 % von jetzt)\n");
    }

    @Test void aBarrierOnTheWayEndsIt() throws Exception {
        turbo();
        world.holds("DEMO-T", "100", "0.90");
        says(call("product_what_if", "change_percent", -12), "\nAuf dem Weg dorthin ist die Knock-out-Schwelle bei 90,00 $ erreicht: Der Schein endet dann sofort.\n");
        keepsQuietAbout(call("product_what_if", "change_percent", -5), "Knock-out-Schwelle bei");
    }

    @Test void whatCannotBeAskedIsExplained() {
        world.holds("DEMO-W", "300", "1.60");
        Instrument other = new Instrument("DEMO-B", "Demo Bank", "", "USD", "", "DEMOB1", null, List.of(), "", "Aktie");
        world.links.put("DEMO-T", ProductLink.searching(TURBO).withTerms(terms(TURBO, ProductType.TURBO_LONG, "90", "90", null), Optional.empty(), NOW).to(other, Optional.empty()));
        assertEquals("Um 100 % oder mehr kann eine Aktie nicht fallen.", refused("product_what_if", "change_percent", -100));
        assertEquals("Der Tag liegt in der Vergangenheit.", refused("product_what_if", "change_percent", 5, "day", "2026-03-01"));
        assertEquals("price ist ein Kurs und größer als null.", refused("product_what_if", "price", 0));
        world.holds("DEMO-T", "100", "0.90");
        says(refused("product_what_if", "price", 95), "Ein Kurs gilt nur für eine Aktie", "change_percent");
    }

    // ── Keep, sell or change ────────────────────────────────────

    @Test void theThreeWaysStandSideBySide() throws Exception {
        world.holds("DEMO-W", "300", "1.60");
        found = List.of(world.found(terms(product("", "Demo Lang", "DEMOL1"), ProductType.CLASSIC_CALL, "110", null, LocalDate.of(2026, 9, 18)), "2.52", Fit.SUITABLE));
        String text = call("product_switch", "show", true);
        says(text, "\nHalten: Die Aktie muss bis 19. Juni noch 26 % steigen, damit du im Plus bist. Bleibt die Aktie, wo sie ist, bringt der Verkauf am 19. Juni 0,00 €.\n",
                "\nVerkaufen: bringt jetzt 600,00 € für 300 Stück im Depot, +120,00 € (+25 %) gegenüber dem Kauf, vor etwa 5,00 € Gebühr.\n",
                "\nWechseln, ein Nachfolger:\n1. Call 110,00 $, bis 18.09.2026 (DEMOL1), kostet 2,52 €, ", " 234 Stück für das Geld aus dem Verkauf. Der Wechsel kostet etwa 14,68 €", "gesendet wird dabei nichts",
                "Die Karte dazu steht jetzt auf dem Bildschirm des Nutzers.");
        assertEquals(List.of("Demo Call mit Nachfolgern"), cards);
    }

    @Test void withoutASuccessorTheReasonStandsThere() throws Exception {
        String text = call("product_switch", "security", "Demo Call");
        says(text, "\nNicht im Depot. ", "\nStattdessen: Es gibt gerade keinen passenden Nachfolger.\n");
        keepsQuietAbout(text, "Verkauf und Kauf");
        world.holds("DEMO-W", "300", "1.60");
        nothing = "Für diese Aktie gibt es keine Scheine.";
        says(call("product_switch"), "\nVerkaufen: bringt jetzt 600,00 €", "\nWechseln: Für diese Aktie gibt es keine Scheine.\n");
    }

    @Test void amongSeveralOnlyThoseWhoseTimeRunsOutAreCompared() throws Exception {
        turbo();
        world.holds("DEMO-T", "100", "0.90");
        world.holds("DEMO-W", "300", "1.60");
        String text = call("product_switch", "show", true);
        says(text, "Bei keinem der 2 Scheine und Zertifikate drängt die Zeit:\n- Demo Turbo (WKN DEMOT1), ", "\n- Demo Call (WKN DEMOW1), ");
        assertEquals(List.of(), cards, "it is not about one product");

        world.links.put("DEMO-W", link(WARRANT, terms(WARRANT, ProductType.CLASSIC_CALL, "110", null, LocalDate.of(2026, 3, 20))));
        text = call("product_switch");
        says(text, "Demo Call (WKN DEMOW1)\n", "\nHalten: ");
        keepsQuietAbout(text, "Demo Turbo");
        says(call("product_switch", "security", "Demo Turbo"), "Demo Turbo (WKN DEMOT1)\n", "\nHalten: ");
    }

    // ── When a model gets them ──────────────────────────────────

    @Test void theWordsOfTheUserOpenThem() {
        ToolTopic topic = toolbox.topics().stream().filter(one -> one.id().equals("product")).findFirst().orElseThrow();
        for (String said : List.of("Was wird aus meinem Schein, wenn die Aktie 5 % fällt?", "Halten, verkaufen oder wechseln?", "Welche Optionsscheine habe ich?", "Wie weit ist der Knock-out weg?")) {
            assertTrue(topic.meant(said) > 0, said);
        }
        for (String said : List.of("Das ist wahrscheinlich falsch.", "Wann erscheinen die Zahlen?", "Zeig mir den Chart von Siemens.")) assertEquals(0, topic.meant(said), said);
        assertTrue(topic.guide().contains("product_what_if") && topic.guide().contains("product_switch"));
    }

    private void reports(LocalDate day, Double usual) {
        UpcomingEvent report = new UpcomingEvent(UpcomingEvent.Type.REPORT, day, Optional.empty(), false, "Quartalszahlen", "Quartalszahlen am " + day.getDayOfMonth() + ". März.",
                usual == null ? OptionalDouble.empty() : OptionalDouble.of(usual), Optional.empty());
        events = (UpcomingEvents) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {UpcomingEvents.class},
                (proxy, method, arguments) -> method.getName().equals("nextReport") ? Optional.of(report) : null);
    }
}
