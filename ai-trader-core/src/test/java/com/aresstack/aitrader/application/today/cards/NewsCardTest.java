package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.Watchlist;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NewsCardTest {
    private static final String ALPHA = "XX000000DE01", CALL = "XX000000DE04", SHARE = "XX000000US01", FOREIGN = "XX000000US09";
    private final TodayMarket market = new TodayMarket("2026-03-04T13:30:00");
    private Map<String, Underlyings.Behind> behind = Map.of();
    private List<Watchlist> lists;
    private int next = 1;

    NewsCardTest() {
        market.add(ALPHA, "Demo Alpha AG", "EUR");
        market.add(CALL, "Demo Call 120", "EUR");
        market.add(SHARE, "Demo Chip Corp.", "USD");
        lists = List.of(market.watchlist("Meine", ALPHA, CALL));
    }

    private void news(String time, String headline, String... isins) {
        market.news.add(new NewsHeadline("N" + next++, TodayMarket.berlin(time), headline, "dpa-AFX", List.of(isins).stream().map(isin -> "I-" + isin).toList()));
    }

    private TodayContent load() {
        OwnValues values = new OwnValues(() -> lists, DepotSource.none(), DepotSource.none(), market.instruments(), (Instrument security) -> Optional.ofNullable(behind.get(security.isin())));
        return new NewsCard(new Headlines(new LiveNews(market), () -> null, () -> market.now, TodayMarket.AT_ONCE, market.nanos::get), values).load(market.moment());
    }

    private static List<String> texts(TodayContent content) {
        return content.lines().stream().map(line -> line.lead() + " | " + line.text() + (line.note().isEmpty() ? "" : " | " + line.note())).toList();
    }

    @Test
    void ownNewsComeFirstThenWhatMovesTheMarkets() {
        news("2026-03-04T12:10:00", "Aktien Frankfurt: Dax steigt nach starken Zahlen aus der Autobranche");
        news("2026-03-04T09:05:00", "dpa-AFX: Demo Alpha hebt Prognose für das laufende Jahr an", ALPHA);
        news("2026-03-04T10:00:00", "EZB lässt Leitzins unverändert");
        TodayContent content = load();
        assertEquals(List.of("9:05 | Demo Alpha hebt Prognose für das laufende Jahr an | Demo Alpha AG",
                "12:10 | Aktien Frankfurt: Dax steigt nach starken Zahlen aus der Autobranche", "10:00 | EZB lässt Leitzins unverändert"), texts(content),
                "the user's own first, each part from the newest down");
        TodayLine own = content.lines().get(0);
        assertTrue(own.own());
        assertEquals(PanelKind.NEWS, own.target().window());
        assertEquals("N2", own.target().reference());
        assertEquals("I-" + ALPHA, own.target().instrument().id());
        assertFalse(content.pending());
    }

    @Test
    void theShareBehindAWarrantBringsItsNews() {
        behind = Map.of(CALL, new Underlyings.Behind(market.instrument(SHARE), market.listings.get(SHARE), LocalDate.of(2026, 9, 18), null));
        news("2026-03-04T08:00:00", "Demo Chip übertrifft Erwartungen im Quartal deutlich", SHARE);
        assertEquals(List.of("8:00 | Demo Chip übertrifft Erwartungen im Quartal deutlich | Demo Chip Corp."), texts(load()));
        behind = Map.of();
        assertTrue(load().lines().isEmpty());
    }

    @Test
    void whatConcernsNobodyStaysOut() {
        news("2026-03-04T08:00:00", "Fremde Firma meldet Rekordumsatz im ersten Quartal", FOREIGN);
        news("2026-03-04T08:10:00", "dpa-AFX Überblick: UNTERNEHMEN vom 04.03.2026 - 08.00 Uhr");
        news("2026-03-04T08:20:00", "Fed officials see rates on hold for longer");
        news("2026-03-04T08:30:00", "Optionsscheine auf den DAX: neue Hebelprodukte");
        assertTrue(load().lines().isEmpty());
    }

    @Test
    void theSameStoryIsToldOnceAndOldOnesNotAtAll() {
        news("2026-03-04T12:00:00", "ROUNDUP 2: Ölpreise steigen nach Angriff auf Raffinerie weiter");
        news("2026-03-04T11:00:00", "Ölpreise steigen nach Angriff auf Raffinerie weiter");
        news("2026-03-01T11:00:00", "Inflation im Euroraum sinkt überraschend");
        assertEquals(List.of("12:00 | Ölpreise steigen nach Angriff auf Raffinerie weiter"), texts(load()));
    }

    @Test
    void manyOwnNewsLeaveRoomForTheMarkets() {
        for (int i = 0; i < 6; i++) news("2026-03-04T0" + (i + 1) + ":00:00", "Demo Alpha Meldung Nummer " + i + ": Auftrag über " + i + " Mio. Euro erhalten", ALPHA);
        news("2026-03-04T10:00:00", "EZB lässt Leitzins unverändert");
        news("2026-03-04T11:00:00", "US-Inflation sinkt im Februar stärker als erwartet");
        news("2026-03-04T12:00:00", "Ölpreis fällt unter 70 Dollar");
        TodayContent content = load();
        assertEquals(5, content.lines().size());
        // Two of the same company at most, the rest is about the markets.
        assertEquals(2, content.lines().stream().filter(TodayLine::own).count());
    }

    @Test
    void theMarksOfTheAgenciesAreLeftOut() {
        assertEquals("Aktien Frankfurt: Dax fester", Headlines.clean("dpa-AFX: ROUNDUP 2/Aktien Frankfurt: Dax fester"));
        assertEquals("Demo AG: Vorstand wechselt", Headlines.clean("EQS-Adhoc: Demo AG: Vorstand wechselt"));
        assertEquals("Zahlen über Erwartungen", Headlines.clean("AKTIE IM FOKUS 3: Zahlen über Erwartungen"));
        assertEquals("", Headlines.clean(null));
    }

    @Test
    void whileTheFirstAnswerIsMissingTheCardWaits() {
        OwnValues values = new OwnValues(() -> lists, DepotSource.none(), DepotSource.none(), market.instruments(), Underlyings.none());
        NewsCard card = new NewsCard(new Headlines(new LiveNews(market), () -> null, () -> market.now, task -> { }, market.nanos::get), values);
        assertTrue(card.load(market.moment()).pending());
    }
}
