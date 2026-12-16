package com.aresstack.aitrader.adapter.tbmx;

import java.util.Optional;

record TbmxFrames(long id, String type, String payload) {
    static Optional<TbmxFrames> parse(String message) {
        String[] parts = message.split(" ", 3);
        if (parts.length < 2) return Optional.empty();
        try {
            return Optional.of(new TbmxFrames(Long.parseLong(parts[0]), parts[1],
                    parts.length == 3 ? parts[2] : ""));
        } catch (NumberFormatException ignored) {
            return Optional.empty();
        }
    }

    static String subscribe(long id, String topic) {
        return "sub " + id + " " + topic;
    }
}
