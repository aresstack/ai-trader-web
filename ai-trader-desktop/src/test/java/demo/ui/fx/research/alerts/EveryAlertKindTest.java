package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingScope;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.drawing.HorizontalLineTool;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.HistoricalChartView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every kind of alarm goes off in the whole running program: those that follow the price with a card while it moves, the
 * others after some weeks in which the program was off. A kind of which nobody has seen that yet fails here.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class EveryAlertKindTest {
    private static final Set<String> MOVING = Set.of("price", "change", "trailing", "entry", "extreme", "volume", "average", "rsi", "drawing",
            "knock_out", "order_near", "order_done");
    private static final Set<String> AWAY = Set.of("signal", "pattern", "news", "insider", "analysts", "date", "screener", "time", "order_done");
    @TempDir Path home;
    private final Set<String> seen = new TreeSet<>();
    private DemoDesk program;
    private Cards cards;

    /** The program at this moment, with whatever an earlier run has left. */
    private void start(String time) throws Exception {
        program = DemoDesk.open(home, time);
        cards = new Cards(program);
    }

    @AfterEach void close() throws Exception {
        if (program != null) program.close();
    }

    private AlertDesk desk() {
        return program.services().find(AlertDesk.class).orElseThrow();
    }

    private Alert set(String kind, Instrument security, String... settings) {
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < settings.length; i += 2) values.put(settings[i], settings[i + 1]);
        AlertKind known = desk().kinds().find(kind).orElseThrow();
        if (security != null) assertEquals(Optional.empty(), known.unavailable(security), kind);
        return desk().add(AlertRequest.of(security, null, known.read(values)));
    }

    /** Sets an alarm that follows the price and waits until it does. */
    private Alert follow(String kind, Instrument security, String... settings) throws Exception {
        Alert alert = set(kind, security, settings);
        await(alert.line() + " is watched", () -> desk().view(alert.id()).orElseThrow().spot() != null && desk().view(alert.id()).orElseThrow().waiting().isEmpty());
        return alert;
    }

    /** Waits until this alarm has gone off and its card says so; that it was set stands on a card as well. */
    private void goesOff(Alert alert, String words) throws Exception {
        await(alert.line() + " goes off", () -> desk().find(alert.id()).orElseThrow().unseen());
        await("a card says: " + words, () -> cards.all().stream().anyMatch(card -> card.contains(words) && !card.contains("Alarm gesetzt")));
        seen.add(alert.condition().kind());
    }

    private void moves(Instrument security, double factor) {
        BigDecimal to = program.price(security).multiply(BigDecimal.valueOf(factor)).setScale(2, RoundingMode.HALF_UP);
        program.quote(venue(security), to.toPlainString(), to.toPlainString());
    }

    private static Listing venue(Instrument security) {
        return DemoMarket.listing(security, security.exchangeIds().getFirst());
    }

    @Test void whatFollowsThePriceSaysSoOnACardWhileItMoves() throws Exception {
        start("2026-03-02T11:30:00Z");
        Set<String> tried = new TreeSet<>(MOVING);
        tried.addAll(AWAY);
        assertEquals(tried, desk().kinds().all().stream().map(AlertKind::id).collect(Collectors.toCollection(TreeSet::new)), "every kind is tried here");

        goesOff(set("knock_out", program.instrument("DEMO-TL1"), "percent", "15"), " bis Knock-out");
        anOrderOfOnesOwn(program.instrument("DEMO-A"));

        Instrument share = program.instrument("DEMO-T1");
        Alert alert = follow("price", share, "side", "below", "price", program.price(share).multiply(new BigDecimal("0.98")).toPlainString());
        moves(share, 0.95);
        goesOff(alert, share.name() + " unter ");

        // It is the one that has already fallen by four percent this morning.
        share = program.instrument("DEMO-C");
        alert = follow("change", share, "percent", "6", "direction", "down", "since", "today");
        moves(share, 0.95);
        goesOff(alert, share.name() + " heute −");

        share = program.instrument("DEMO-D");
        alert = follow("trailing", share, "percent", "2");
        BigDecimal before = desk().view(alert.id()).orElseThrow().mark();
        moves(share, 1.05);
        String id = alert.id();
        await("the mark has gone up with the price", () -> desk().view(id).orElseThrow().mark().compareTo(before) > 0);
        moves(share, 0.97);
        goesOff(alert, share.name() + " 2 % unter dem Hoch");

        share = program.instrument("DEMO-E");
        alert = follow("extreme", share, "side", "high");
        moves(share, 1.2);
        goesOff(alert, share.name() + " neues 52-Wochen-Hoch");

        share = program.instrument("DEMO-G");
        alert = follow("volume", share, "times", "2");
        tenTimesTheVolume(share);
        goesOff(alert, share.name() + " 4,3-mal so viel Handel wie üblich");

        share = program.instrument("DEMO-H");
        alert = follow("average", share, "side", "above", "average", "SMA 20", "bars", "day");
        moves(share, 1.2);
        goesOff(alert, share.name() + " über SMA 20");

        // The price does not wait until its course of the last months has been fetched.
        share = company("Demo Versicherung AG");
        alert = set("rsi", share, "side", "above", "level", "70");
        String fresh = alert.id();
        await("its first price is known", () -> desk().find(fresh).orElseThrow().createdPrice() != null);
        moves(share, 1.5);
        goesOff(alert, share.name() + " RSI über 70");

        share = company("Demo Software SE");
        alert = follow("drawing", share, "side", "below", "line", lineBelow(share));
        moves(share, 0.95);
        goesOff(alert, share.name() + " unter Linie");
        assertEquals(new TreeSet<>(MOVING), seen);
    }

    /** The price comes close to it, it is executed, and from then on there is a price that was paid. */
    private void anOrderOfOnesOwn(Instrument share) throws Exception {
        Alert executed = desk().all().stream().filter(alert -> alert.condition().kind().equals("order_done")).findFirst().orElseThrow();
        AccountId depot = program.context().accountOverview().selectedProperty().get();
        String price = program.price(share).toPlainString();
        program.account().workingOrder(depot, "DEMO-OWN", share.id(), OrderDraft.Side.BUY, "10", price);
        await("the order is known", () -> desk().kinds().find("order_near").orElseThrow().unavailable(share).isEmpty());
        goesOff(set("order_near", share, "percent", "1"), share.name() + " nahe an deiner Order");
        program.account().fill(depot, "DEMO-OWN", "10", price);
        cards.saying("Kauf 10 Stück " + share.name());
        goesOff(executed, "Order ausgeführt");
        await("the entry price is known", () -> desk().kinds().find("entry").orElseThrow().unavailable(share).isEmpty());
        Alert entry = follow("entry", share, "percent", "20", "side", "above");
        moves(share, 1.4);
        goesOff(entry, " über Einstand");
    }

    private void tenTimesTheVolume(Instrument share) {
        MarketDataSnapshot now = program.context().overview().marketData(venue(share));
        program.services().find(DemoMarket.class).orElseThrow().quote(new MarketDataSnapshot(now.listing(), now.quality(), now.last(), now.bid(), now.ask(), now.previousClose(),
                now.open(), now.high(), now.low(), Optional.of(now.dayVolume().orElseThrow().multiply(BigDecimal.TEN)), now.receivedAt()));
    }

    /** Draws a line a little below the price into the chart and names it the way the alarm does. */
    private String lineBelow(Instrument share) throws Exception {
        DrawingScope chart = DrawingScope.of(program.context().overview().listings(share).getFirst());
        double at = program.price(share).doubleValue() * 0.98;
        onFx(() -> {
            HistoricalChartView.sharedDrawingStore().save(chart, List.of(new Drawing("line", HorizontalLineTool.ID,
                    List.of(new ChartPoint(Instant.parse("2026-03-01T10:00:00Z"), at)), DrawingStyle.DEFAULT, Map.of())));
            return null;
        });
        return chart.key() + "#line";
    }

    private static Instrument company(String name) {
        return DemoCompanies.all().stream().map(DemoCompanies.Company::instrument).filter(share -> share.name().equals(name)).findFirst().orElseThrow();
    }

    @Test void whatHappenedInWeeksOfAbsenceIsToldAtTheNextStart() throws Exception {
        start("2026-02-09T11:30:00Z");
        Instrument share = program.instrument("DEMO-A");
        // Which of them shows something within three weeks is up to the invented prices.
        for (DemoCompanies.Company one : DemoCompanies.all()) {
            set("signal", one.instrument());
            set("pattern", one.instrument());
        }
        set("news", share);
        set("insider", program.instrument("DEMO-US"));
        set("analysts", share);
        set("time", null, "when", "2026-02-12T14:00", "title", "Notenbank beginnt");
        for (DemoCompanies.Company one : DemoCompanies.all()) set("date", one.instrument(), "what", "any", "days", "0");
        AlertField.Choice search = program.services().find(AlertSearches.class).orElseThrow().choices().getFirst();
        set("screener", null, "profile", search.value(), "name", search.label());
        await("the first look is over", () -> desk().views().stream().allMatch(view -> view.waiting().isEmpty())
                && desk().all().stream().filter(alert -> Set.of("signal", "pattern").contains(alert.condition().kind())).allMatch(alert -> alert.memory().get("closed").isPresent()));
        assertEquals(List.of(), desk().all().stream().filter(alert -> alert.last() != null && !alert.condition().kind().equals("screener")).map(Alert::line).toList(),
                "what was there before an alarm is no news");
        program.close();

        start("2026-03-02T11:30:00Z");
        await("everything has been told: " + AWAY, () -> {
            seen.clear();
            desk().all().stream().filter(Alert::unseen).map(alert -> alert.condition().kind()).forEach(seen::add);
            return seen.equals(new TreeSet<>(AWAY));
        });
        cards.saying("Alarme, während du weg warst");
        cards.shot("alerts-weeks-away.png");
        for (Alert alert : desk().all()) assertTrue(!alert.unseen() || !alert.last().sentence().isEmpty(), alert.line());
    }
}
