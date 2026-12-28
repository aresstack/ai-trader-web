package com.aresstack.aitrader.adapter.tbmx;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * One answer of an order service: the order it concerns, the steps the request went through and,
 * for a price request, the offered prices. The last step says where the request stands.
 */
record TbmxOrderAction(String orderId, List<Step> progress, Quote quote) {
    private static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    enum Status {
        /** The broker has the request and works on it. */
        RECEIVED,
        /** The trading venue or partner has not answered yet. */
        WAITING,
        /** The broker holds the order back until its notices are confirmed. */
        CONFIRMATION_NEEDED,
        FAILED,
        SUCCEEDED,
        /** The broker itself does not know what became of the request. */
        UNKNOWN;

        boolean finished() {
            return this == CONFIRMATION_NEEDED || this == FAILED || this == SUCCEEDED || this == UNKNOWN;
        }
    }

    record Step(Status status, String message) {
    }

    /** Prices of a price request; either side may be missing. */
    record Quote(BigDecimal bid, BigDecimal ask, Instant validUntil) {
    }

    TbmxOrderAction {
        progress = List.copyOf(progress);
    }

    /** Where the request stands, or null while the broker has reported no step. */
    Status status() {
        return progress.isEmpty() ? null : progress.get(progress.size() - 1).status();
    }

    /** Everything the broker said along the way, one notice per line. */
    String messages() {
        StringBuilder text = new StringBuilder();
        for (Step step : progress) {
            if (step.message().isBlank()) continue;
            if (text.length() > 0) text.append('\n');
            text.append(step.message());
        }
        return text.toString();
    }

    static TbmxOrderAction decode(String payload) {
        JsonNode root;
        try {
            root = JSON.readTree(payload);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Die Antwort des Orderdienstes konnte nicht gelesen werden.");
        }
        if (root == null || !root.isObject()) throw new IllegalStateException("Unbekanntes Format der Orderantwort.");
        List<Step> steps = new ArrayList<>();
        for (JsonNode step : root.path("progress")) {
            steps.add(new Step(status(step.path("status")), step.path("message").isTextual() ? step.path("message").textValue() : ""));
        }
        JsonNode id = root.path("orderId");
        JsonNode quote = root.path("quote");
        return new TbmxOrderAction(id.isTextual() ? id.textValue() : id.isIntegralNumber() ? id.asText() : null, steps,
                quote.isObject() ? new Quote(price(quote.path("bid")), price(quote.path("ask")),
                        TbmxAccountDataPort.time(quote.path("expiryTime"))) : null);
    }

    /** A status this application does not know counts as unclear, never as success. */
    private static Status status(JsonNode node) {
        if (!node.isTextual()) return Status.UNKNOWN;
        return switch (node.textValue()) {
            case "received" -> Status.RECEIVED;
            case "waiting" -> Status.WAITING;
            case "confirmationNeeded" -> Status.CONFIRMATION_NEEDED;
            case "failed" -> Status.FAILED;
            case "succeeded" -> Status.SUCCEEDED;
            default -> Status.UNKNOWN;
        };
    }

    private static BigDecimal price(JsonNode side) {
        return side.path("price").isNumber() ? side.path("price").decimalValue() : null;
    }

    /**
     * Send one request and wait for the answer that finishes it. The request is sent exactly once;
     * without a finishing answer in time the caller learns that the outcome is open.
     */
    static TbmxOrderAction await(TbmxOrderChannel channel, String topic, long timeoutMillis) throws TimeoutException {
        CompletableFuture<TbmxOrderAction> finished = new CompletableFuture<>();
        AutoCloseable stream = channel.open(topic, payload -> {
            try {
                TbmxOrderAction action = decode(payload);
                if (action.status() != null && action.status().finished()) finished.complete(action);
            } catch (RuntimeException unreadable) {
                finished.completeExceptionally(unreadable);
            }
        }, finished::completeExceptionally);
        try {
            return finished.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new TimeoutException("Warten abgebrochen.");
        } catch (ExecutionException failed) {
            // A broken stream after sending says nothing about the request itself.
            throw new TimeoutException(String.valueOf(failed.getCause() == null ? failed : failed.getCause().getMessage()));
        } finally {
            try {
                stream.close();
            } catch (Exception ignored) {
                // The stream of a finished request is already gone.
            }
        }
    }
}
