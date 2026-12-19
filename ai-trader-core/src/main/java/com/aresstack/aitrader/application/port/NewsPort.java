package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.NewsHistoryMode;
import java.time.Instant;
import java.util.List;

public interface NewsPort {
    List<NewsHeadline> loadNews();

    /** Headlines changed at or after {@code since}; only meaningful for {@link NewsHistoryMode#SERVER_HISTORY}. */
    default List<NewsHeadline> loadNews(Instant since) {
        return loadNews();
    }

    /** Snapshot providers ignore periods; the application then filters locally. */
    default NewsHistoryMode historyMode() {
        return NewsHistoryMode.SNAPSHOT;
    }
}
