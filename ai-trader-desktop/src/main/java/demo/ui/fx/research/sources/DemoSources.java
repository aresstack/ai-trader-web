package demo.ui.fx.research.sources;

import com.aresstack.aitrader.application.sources.DataSource;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.Watched;

import java.time.Duration;

/** Invented states of the providers for the demo, one of every kind; nothing outside is asked and nothing is logged. */
public final class DemoSources {
    private DemoSources() {
    }

    public static void fill(DataSources sources) {
        sources.keepOutOfLog();
        delivers(sources, SourceCatalog.COMDIRECT, Watched.QUOTES, 1, 40);
        delivers(sources, SourceCatalog.MORGAN_STANLEY, Watched.UNDERLYINGS, 1, 310);
        delivers(sources, SourceCatalog.INFORMER, Watched.FIGURES, 34, 6_200);
        delivers(sources, SourceCatalog.CUSTOMER, Watched.RATINGS, 12, 8_400);
        delivers(sources, SourceCatalog.SEC, Watched.FIGURES, 52, 1_900);
        sources.answered(SourceCatalog.SEC.id(), Watched.FILINGS, 14, Duration.ofMillis(700));
        waits(sources, SourceCatalog.FINNHUB, SourceNeed.Kind.KEY, "in KeePass fehlt der Eintrag „Finnhub“ mit dem Schlüssel");
        delivers(sources, SourceCatalog.COMDIRECT_NEWS, Watched.NEWS, 20, 1_100);
        delivers(sources, SourceCatalog.FEEDS, "Demo-Börsenfeed", 28, 480);
        sources.add(SourceCatalog.FEEDS, null, () -> {
            sources.answered(SourceCatalog.FEEDS.id(), "Demo-Börsenfeed", 28, Duration.ofMillis(480));
            sources.failed(SourceCatalog.FEEDS.id(), "Demo-Weltfeed", "Abruf abgelehnt (HTTP 403)", null, Duration.ofMillis(210));
        });
        sources.check(SourceCatalog.FEEDS.id());
        delivers(sources, SourceCatalog.SUBSCRIPTIONS, "Zölle Halbleiter", 9, 620);
        sources.add(SourceCatalog.GDELT, null, () -> sources.failed(SourceCatalog.GDELT.id(), Watched.NEWS,
                "GDELT ist nicht erreichbar (keine Antwort in der erlaubten Zeit).", null, Duration.ofSeconds(60)));
        sources.check(SourceCatalog.GDELT.id());
        waits(sources, SourceCatalog.MARKETAUX, SourceNeed.Kind.SWITCHED_OFF, "ausgeschaltet");
        waits(sources, SourceCatalog.FINVIZ, SourceNeed.Kind.KEY, "kein Zugang zum Export eingetragen");
        delivers(sources, SourceCatalog.TREASURY, Watched.RATES, 65, 900);
        delivers(sources, SourceCatalog.NEW_YORK_FED, Watched.RATES, 10, 500);
        delivers(sources, SourceCatalog.ECB, Watched.RATES, 10, 400);
        sources.answered(SourceCatalog.ECB.id(), Watched.EXCHANGE, 30, Duration.ofMillis(350));
        sources.answered(SourceCatalog.ECB.id(), Watched.CURVES, 1, Duration.ofMillis(500));
        delivers(sources, SourceCatalog.FINVIZ_CALENDAR, Watched.EVENTS, 61, 1_300);
        delivers(sources, SourceCatalog.COMDIRECT_CALENDAR, Watched.EVENTS, 118, 2_100);
        delivers(sources, SourceCatalog.DESTATIS, Watched.EVENTS, 23, 800);
        waits(sources, SourceCatalog.ARGOS, SourceNeed.Kind.SETUP, "nicht eingerichtet, die Adresse fehlt");
    }

    /** Someone tries out setting up a provider: whatever was entered, it delivers invented headlines from now on. */
    public static void setUp(DataSources sources, DataSource source) {
        delivers(sources, source, Watched.NEWS, 20, 600);
    }

    /** Someone switches a provider off: it is not asked any more until it is set up again. */
    public static void switchOff(DataSources sources, DataSource source) {
        waits(sources, source, SourceNeed.Kind.SWITCHED_OFF, "ausgeschaltet");
    }

    private static void delivers(DataSources sources, DataSource source, String part, int items, long millis) {
        sources.add(source, null, () -> sources.answered(source.id(), part, items, Duration.ofMillis(millis)));
        sources.check(source.id());
    }

    private static void waits(DataSources sources, DataSource source, SourceNeed.Kind kind, String text) {
        SourceNeed need = new SourceNeed(kind, text);
        sources.add(source, () -> need, null);
        sources.waiting(source.id(), need);
    }
}
