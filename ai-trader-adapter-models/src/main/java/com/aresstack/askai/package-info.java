/**
 * AskAI's wire to OpenAI-compatible model services, taken over from aresstack/askai at commit d89d1c5 with its
 * package names: the message and tool types of {@code agent-model-runtime-api} (package
 * {@code agent.model.port}, unchanged) and the provider of {@code askai-app} (package {@code modelport.provider}).
 *
 * <p>Changed against the original, because AskAI's settings classes did not come along: in
 * {@code OpenAiCompatibleModelProvider} and {@code ModelProvider} four messages name the slot as it is instead of
 * through {@code ModelPortSettings.describe}, the hint to the environment variable for the key is gone, and the
 * rule for models that cannot turn thinking off (names starting with {@code gpt-oss}) stands in place.
 * {@code TokenUsage} also carries what the service charged for a call ({@code usage.cost} at OpenRouter), and
 * {@code OpenAiResponseReader} reads it. Nothing else differs; take later fixes from AskAI the same way.
 */
package com.aresstack.askai;
