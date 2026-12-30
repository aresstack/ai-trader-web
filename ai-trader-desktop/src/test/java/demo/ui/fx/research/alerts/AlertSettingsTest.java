package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.analysis.alerts.AverageCondition;
import com.aresstack.aitrader.analysis.alerts.SignalCondition;
import com.aresstack.aitrader.analysis.evidence.PatternCondition;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.conditions.ChangeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.NewsCondition;
import com.aresstack.aitrader.domain.alerts.conditions.OrderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TimeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TrailingCondition;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a language model writes as the settings of an alarm, in the ways models write such things. */
class AlertSettingsTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-02T11:30:00Z"), ZoneOffset.UTC);

    private static Map<String, String> read(AlertKind kind, String written) {
        return new AlertSettings(kind, kind.fields()).read(written);
    }

    private static String refused(AlertKind kind, String written) {
        return assertThrows(IllegalArgumentException.class, () -> read(kind, written)).getMessage();
    }

    @Test void namesWithValuesHoweverTheyAreSeparated() {
        Map<String, String> wanted = Map.of("percent", "5", "direction", "down", "since", "set");
        AlertKind change = new ChangeCondition.Kind();
        assertEquals(wanted, read(change, "percent=5; direction=down; since=set"));
        assertEquals(wanted, read(change, "percent: 5, direction: im Minus, since: seit dem Setzen"));
        assertEquals(wanted, read(change, "{\"percent\": 5, \"direction\": \"down\", \"since\": \"set\"}"));
        assertEquals(wanted, read(change, "Percent = 5 %\nDirection = minus\nSince = set"));
        assertEquals(Map.of(), read(change, "  "));
    }

    @Test void theOnlyThingThereIsToEnterNeedsNoName() {
        assertEquals(Map.of("percent", "7.5"), read(new TrailingCondition.Kind(), "7,5 %"));
        assertEquals(Map.of("words", "Gewinnwarnung, Übernahme"), read(new NewsCondition.Kind(), "Gewinnwarnung, Übernahme"));
        assertEquals(Map.of("percent", "4"), read(new ChangeCondition.Kind(), "4"));
        assertEquals(Map.of(), read(new OrderCondition.Kind(), "alle"), "there is nothing to say about this one");
        assertTrue(refused(new TimeCondition.Kind(CLOCK), "15:30").contains("name=wert"), "it could be the time or the words");
    }

    /** What the user is told may hold anything. */
    @Test void wordsKeepTheirSigns() {
        Map<String, String> settings = read(new TimeCondition.Kind(CLOCK), "when=morgen 9:00; title=EZB: Zinsen; danach Pressekonferenz, 14:45");
        assertEquals(Map.of("when", "morgen 9:00", "title", "EZB: Zinsen; danach Pressekonferenz, 14:45"), settings);
        assertEquals("EZB: Zinsen; danach Pressekonferenz, 14:45", ((TimeCondition) new TimeCondition.Kind(CLOCK).read(settings)).title());
    }

    @Test void aDecimalPointIsNoThousand() {
        AlertKind price = new PriceCondition.Kind();
        assertEquals("1.2340", read(price, "price=1.234").get("price"));
        assertEquals("1234.50", read(price, "price=1.234,50 €").get("price"));
        assertEquals(PriceCondition.below(new java.math.BigDecimal("1.2340")), price.read(read(price, "price=1.234; side=fällt unter")));
    }

    @Test void whatTheUserReadsInAListCountsAsWell() {
        AlertKind price = new PriceCondition.Kind(), average = new AverageCondition.Kind(Evidence::none);
        assertEquals("below", read(price, "side=unter").get("side"));
        assertEquals("close", read(price, "when=zum Tagesschluss").get("when"));
        assertEquals("sma-200", read(average, "average=SMA 200").get("average"));
        assertEquals("GD 65", read(average, "average=GD 65").get("average"), "the kind knows more averages than its list");
        assertEquals("sma-65", average.read(read(average, "average=GD 65")).settings().get("average"));
        assertEquals("macd/up", read(new SignalCondition.Kind(Evidence::none), "signal=macd/up").get("signal"));
        assertEquals("buy", read(new PatternCondition.Kind(Evidence::none), "Kaufmuster").get("pattern"));
    }

    @Test void whatIsWrongIsSaidWithWhatThereIs() {
        AlertKind change = new ChangeCondition.Kind();
        assertTrue(refused(change, "prozent=5; direction=down").contains("keine Angabe „prozent“. Es gibt: percent (%, Vorgabe 5); direction = down (im Minus), up (im Plus), any (Bewegung)"),
                refused(change, "prozent=5; direction=down"));
        assertTrue(refused(change, "percent=5; richtung=down").contains("keine Angabe „richtung“"), refused(change, "percent=5; richtung=down"));
        assertTrue(refused(change, "direction=seitwärts").contains("Es gibt down (im Minus), up (im Plus), any (Bewegung)"), refused(change, "direction=seitwärts"));
    }

    @Test void aLongListIsCutUnlessSomebodyAsksForIt() {
        AlertKind pattern = new PatternCondition.Kind(Evidence::none);
        String shortly = new AlertSettings(pattern, pattern.fields()).describe(5), all = new AlertSettings(pattern, pattern.fields()).describe(Integer.MAX_VALUE);
        assertTrue(shortly.startsWith("pattern = buy (ein Kaufmuster), sell (ein Verkaufsmuster)") && shortly.endsWith(" weitere"), shortly);
        assertTrue(all.length() > 1000 && !all.contains("weitere"), all);
    }
}
