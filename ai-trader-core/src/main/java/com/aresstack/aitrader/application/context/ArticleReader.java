package com.aresstack.aitrader.application.context;

/**
 * Reads one article at its publisher, the way a person opens the link. An implementation reads only what is
 * freely readable: it gets around no paywall and no block, and it refuses a page whose publisher excludes
 * automatic reading. Nothing it returns is stored.
 */
public interface ArticleReader {
    /**
     * @param text  the readable text of the page, possibly shortened
     * @param note  what the reader has to know about the text, e.g. that it was shortened; may be empty
     */
    record Article(String url, String title, String text, String note) {
        public Article {
            url = url == null ? "" : url;
            title = title == null ? "" : title.strip();
            text = text == null ? "" : text.strip();
            note = note == null ? "" : note.strip();
        }
    }

    /** @throws IllegalStateException with the reason for the reader when the article may not or cannot be read */
    Article read(String url);

    /** A reader that is not set up. */
    static ArticleReader unavailable(String reason) {
        return url -> {
            throw new IllegalStateException(reason);
        };
    }
}
