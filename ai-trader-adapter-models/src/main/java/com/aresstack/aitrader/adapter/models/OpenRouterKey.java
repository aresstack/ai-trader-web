package com.aresstack.aitrader.adapter.models;

import com.aresstack.aitrader.adapter.models.OpenRouterAccount.Answer;

/**
 * Whether OpenRouter knows the key the models are asked with, and what is left of the limit the user gave this key.
 * The list of models is public there, so that it can be read says nothing about a key.
 */
public final class OpenRouterKey {
    public enum State {
        /** The models can be asked with it. */
        WORKS,
        /** The limit set for this key is used up. */
        USED_UP,
        /** There is no key to ask with. */
        NO_KEY,
        /** OpenRouter does not know the key. */
        REFUSED,
        /** A key for managing the account; no model answers to it. */
        MANAGEMENT,
        /** OpenRouter was not reached or answered something else. */
        UNREACHABLE
    }

    /**
     * @param left what is left of the key's own limit in US dollars; null when it has none
     * @param paid whether credit was ever bought; without any only the free models answer
     */
    public record Reading(State state, Double left, boolean paid) {
        public static Reading of(State state) {
            return new Reading(state, null, false);
        }
    }

    private OpenRouterKey() {
    }

    /** Asks OpenRouter about the key; costs nothing. Blocks, so not on the UI thread. */
    public static Reading read(String baseUrl, String key) {
        if (key == null || key.isBlank()) return Reading.of(State.NO_KEY);
        Answer answer = OpenRouterAccount.ask(baseUrl, "key", key);
        if (answer.status() == 401 || answer.status() == 403) return Reading.of(State.REFUSED);
        if (answer.number("usage") == null) return Reading.of(State.UNREACHABLE);
        if (answer.yes("is_management_key")) return Reading.of(State.MANAGEMENT);
        Double left = answer.number("limit_remaining");
        return new Reading(left != null && left <= 0 ? State.USED_UP : State.WORKS, left, !answer.yes("is_free_tier"));
    }
}
