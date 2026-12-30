package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.demo.app.DemoGermanNews;
import com.aresstack.aitrader.application.news.NewsInGerman.Kept;
import com.aresstack.aitrader.application.news.NewsInGerman.Store;
import com.aresstack.aitrader.application.news.NewsInGerman.Texts;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/** The demo's translations, written down in advance, since no language model answers there. Nothing is stored. */
final class DemoTranslations implements Store {
    private final Texts texts;
    private volatile boolean on = true;

    DemoTranslations(Instant now) {
        Map<String, Kept> headlines = new HashMap<>();
        DemoGermanNews.headlines().forEach((english, german) -> headlines.put(english, new Kept(german, now)));
        texts = new Texts(headlines, Map.of());
    }

    @Override public boolean on() {
        return on;
    }

    @Override public void on(boolean wanted) {
        on = wanted;
    }

    @Override public Texts load() {
        return texts;
    }

    @Override public void save(Texts kept) {
    }
}
