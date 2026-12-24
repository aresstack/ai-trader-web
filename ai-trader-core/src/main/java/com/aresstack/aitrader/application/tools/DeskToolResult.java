package com.aresstack.aitrader.application.tools;

import java.util.Objects;

/** What a tool hands back: words, or a picture with a caption. */
public sealed interface DeskToolResult {
    record Text(String text) implements DeskToolResult {
        public Text {
            Objects.requireNonNull(text, "text");
        }
    }

    /** A PNG image. */
    record Picture(byte[] png, String caption) implements DeskToolResult {
        public Picture {
            Objects.requireNonNull(png, "png");
            caption = caption == null ? "" : caption;
        }
    }

    static DeskToolResult text(String text) {
        return new Text(text);
    }
}
