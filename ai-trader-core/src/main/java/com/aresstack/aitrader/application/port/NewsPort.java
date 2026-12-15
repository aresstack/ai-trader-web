package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.NewsHeadline;
import java.util.List;

public interface NewsPort {
    List<NewsHeadline> loadNews();
}
