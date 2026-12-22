package com.aresstack.aitrader.domain.news;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class NewsUrlsTest {
    @Test void trackingParametersHostCaseAndFragmentDoNotMakeANewArticle() {
        String plain = NewsUrls.canonical("https://news.example.test/markets/story-1");
        assertEquals(plain, NewsUrls.canonical("https://News.Example.test/markets/story-1/?utm_source=x&utm_medium=y#top"));
        assertEquals(plain, NewsUrls.canonical("http://news.example.test/markets/story-1?fbclid=abc&cmpid=7"));
        assertEquals("https://example.test/a", NewsUrls.canonical("https://www.example.test/a"));
    }

    @Test void contentParametersStayPartOfTheAddress() {
        assertEquals("https://example.test/article?id=41&page=2",
                NewsUrls.canonical("https://example.test/article?id=41&utm_campaign=z&page=2"));
        assertNotEquals(NewsUrls.canonical("https://example.test/article?id=41"),
                NewsUrls.canonical("https://example.test/article?id=42"));
    }

    @Test void unparsableAddressIsKeptAsIs() {
        assertEquals("kein link", NewsUrls.canonical(" kein link "));
    }
}
