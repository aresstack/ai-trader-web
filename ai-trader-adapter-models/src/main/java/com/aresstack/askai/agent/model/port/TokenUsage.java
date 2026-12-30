package com.aresstack.askai.agent.model.port;

/**
 * Token accounting of one completed call, as far as the provider reports it ({@code -1} = not reported).
 * Feeds the token budgets of tasks (ADR 0001, 4.4) and the benchmark metrics.
 *
 * <p>Added here: what the service charged for the call, which OpenRouter puts beside the tokens.
 */
public final class TokenUsage {

    private static final TokenUsage UNKNOWN = new TokenUsage(-1, -1);

    private final int promptTokens;
    private final int outputTokens;
    private final double cost;

    public TokenUsage(int promptTokens, int outputTokens) {
        this(promptTokens, outputTokens, Double.NaN);
    }

    /** @param cost US dollars the service charged for the call, NaN when it does not say */
    public TokenUsage(int promptTokens, int outputTokens, double cost) {
        this.promptTokens = promptTokens < 0 ? -1 : promptTokens;
        this.outputTokens = outputTokens < 0 ? -1 : outputTokens;
        this.cost = cost < 0 ? Double.NaN : cost;
    }

    public static TokenUsage unknown() {
        return UNKNOWN;
    }

    /** Tokens of the evaluated prompt, or -1 when not reported. */
    public int getPromptTokens() {
        return promptTokens;
    }

    /** Generated tokens (reasoning included), or -1 when not reported. */
    public int getOutputTokens() {
        return outputTokens;
    }

    /** US dollars the service charged for the call, or NaN when not reported. */
    public double getCost() {
        return cost;
    }
}
