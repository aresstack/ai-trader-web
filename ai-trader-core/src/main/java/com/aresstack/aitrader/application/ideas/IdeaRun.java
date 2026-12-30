package com.aresstack.aitrader.application.ideas;

import java.time.Instant;
import java.util.function.Consumer;

/**
 * What an idea source knows about the run it takes part in.
 *
 * @param now         the moment the ideas are for; nothing that became known later may be used
 * @param preferences what the user wants proposals for
 * @param note        tells the user in plain words what is missing, e.g. "Insidergeschäfte sind gerade nicht erreichbar"
 */
public record IdeaRun(Instant now, IdeaPreferences preferences, Consumer<String> note) {
}
