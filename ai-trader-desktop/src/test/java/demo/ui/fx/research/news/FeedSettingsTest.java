package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.feeds.FeedSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Invented feeds only. */
class FeedSettingsTest {
    private final List<FeedSource> bundled = List.of(
            new FeedSource("alpha", "Alpha Bank", "https://alpha.example.test/press.xml", "", "en", "öffentlich", true),
            new FeedSource("wire", "Test Wire", "https://wire.example.test/all.rss", "", "en", "Bedingungen lesen", false));

    @Test void defaultsApplyWithoutAnySetup(@TempDir Path folder) {
        FeedSettings settings = new FeedSettings(folder.resolve("feeds.json"), bundled);
        assertEquals(List.of("alpha"), settings.active().stream().map(FeedSource::id).toList());
    }

    @Test void theChoiceAndOwnFeedsAreStored(@TempDir Path folder) {
        Path file = folder.resolve("feeds.json");
        new FeedSettings(file, bundled).save(Map.of("alpha", false, "wire", true),
                FeedSettings.parse("Gamma | https://gamma.example.test/rss?s={symbol}\n\nhttps://delta.example.test/feed.xml"));

        FeedSettings again = new FeedSettings(file, bundled);
        List<FeedSource> active = again.active();
        assertEquals(List.of("Test Wire", "Gamma", "delta.example.test"), active.stream().map(FeedSource::label).toList());
        assertEquals("https://gamma.example.test/rss?s={symbol}", active.get(1).companyUrl());
        assertEquals("Gamma | https://gamma.example.test/rss?s={symbol}\nhttps://delta.example.test/feed.xml",
                FeedSettings.format(again.own()));
    }

    @Test void anInvalidAddressChangesNothing(@TempDir Path folder) {
        FeedSettings settings = new FeedSettings(folder.resolve("feeds.json"), bundled);
        assertThrows(IllegalArgumentException.class, () -> FeedSettings.parse("http://unsafe.example.test/feed.xml"));
        assertThrows(IllegalArgumentException.class,
                () -> settings.save(Map.of("alpha", false), List.of(new FeedSettings.Own("", "ftp://x.example.test/feed"))));
        assertEquals(List.of("alpha"), settings.active().stream().map(FeedSource::id).toList());
    }

    /** The SEC contact line must never reach another publisher, whatever its host name ends in. */
    @Test void theContactLineOnlyGoesToTheSec() {
        assertEquals("AiTrader Test Kontakt", MarketIntel.userAgent(java.net.URI.create("https://www.sec.gov/rss/news/press.xml"), "Test Kontakt"));
        assertEquals("AiTrader Test Kontakt", MarketIntel.userAgent(java.net.URI.create("https://sec.gov/x"), " Test Kontakt "));
        assertEquals("AiTrader", MarketIntel.userAgent(java.net.URI.create("https://notsec.gov/feed.xml"), "Test Kontakt"));
        assertEquals("AiTrader", MarketIntel.userAgent(java.net.URI.create("https://www.sec.gov.example.test/feed.xml"), "Test Kontakt"));
        assertEquals("AiTrader", MarketIntel.userAgent(java.net.URI.create("https://www.sec.gov/x"), ""));
    }
}
