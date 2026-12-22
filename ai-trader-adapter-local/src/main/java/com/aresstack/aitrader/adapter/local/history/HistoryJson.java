package com.aresstack.aitrader.adapter.local.history;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;

/**
 * The mapper of the history stores. Decimals are written as text, so a stored amount comes back
 * with every digit and its scale; unknown fields of a newer minor version are ignored.
 */
final class HistoryJson {
    static final ObjectMapper MAPPER = mapper();

    private HistoryJson() {
    }

    private static ObjectMapper mapper() {
        ObjectMapper mapper = VersionedJsonFile.mapper().copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        mapper.configOverride(BigDecimal.class).setFormat(JsonFormat.Value.forShape(JsonFormat.Shape.STRING));
        return mapper;
    }
}
