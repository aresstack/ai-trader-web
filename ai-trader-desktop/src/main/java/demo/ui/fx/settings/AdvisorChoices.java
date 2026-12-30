package demo.ui.fx.settings;

import demo.ui.fx.assistant.AdvisorHabits;
import demo.ui.fx.assistant.ChosenVoice;
import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.setup.access.ModelAccess;

import java.util.Objects;

/**
 * What the user decides about the advisors: the language models they answer with, who reads its answers aloud, and in
 * which voice.
 *
 * @param services who tells the models a service offers
 */
public record AdvisorChoices(ModelSettings models, ModelAccess.Services services, ChosenVoice voice, AdvisorHabits habits) {
    public AdvisorChoices {
        Objects.requireNonNull(models, "models");
        Objects.requireNonNull(services, "services");
        Objects.requireNonNull(voice, "voice");
        Objects.requireNonNull(habits, "habits");
    }
}
