package com.aresstack.aitrader.adapter.models;

import com.aresstack.aitrader.adapter.models.OpenAiCompatibleAdvisorModel.Access;
import com.aresstack.aitrader.application.advisors.AdvisorModelException;
import com.aresstack.aitrader.application.background.ModelPrice;
import com.aresstack.aitrader.application.background.PlainModel;
import com.aresstack.askai.agent.model.port.ModelMessage;
import com.aresstack.askai.agent.model.port.OutputFormat;
import com.aresstack.askai.agent.model.port.ThinkingMode;
import com.aresstack.askai.modelport.provider.OpenAiCompatibleModelProvider;
import com.aresstack.askai.modelport.provider.ProviderCall;
import com.aresstack.askai.modelport.provider.ProviderCompletion;
import com.aresstack.askai.modelport.provider.ProviderException;
import com.aresstack.askai.modelport.provider.ProviderStream;

import java.time.Clock;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Asks the models that are chosen for the advisors one plain question: the same service, the same two models and
 * the same key, but without the advisors' tools. The fast model answers, the larger one what is meant to be
 * thorough. Address, models and key are asked for at every call, so a change of the settings applies at once.
 */
public final class OpenAiCompatiblePlainModel implements PlainModel {
    private final Supplier<Access> access;
    private final ModelPrices prices;

    /** @param access may block (the key comes from KeePass); null or without a model when nothing is set up */
    public OpenAiCompatiblePlainModel(Supplier<Access> access) {
        this(access, Clock.systemUTC());
    }

    OpenAiCompatiblePlainModel(Supplier<Access> access, Clock clock) {
        this.access = access;
        this.prices = new ModelPrices(clock);
    }

    @Override public Offer offer(boolean thorough) {
        Access now;
        try {
            now = access.get();
        } catch (RuntimeException unreadable) {
            return Offer.none("Die Einstellungen der Berater sind nicht lesbar.");
        }
        if (now == null || now.baseUrl().isEmpty() || now.model().isEmpty()) return Offer.none("Es ist noch kein Sprachmodell eingerichtet. Das geht in den Einstellungen unter „Berater“.");
        String model = model(now, thorough);
        ModelPrice price = prices.of(now.baseUrl(), model);
        if (now.key().isEmpty() && !ModelPrices.atHome(now.baseUrl())) {
            return new Offer(model, price, "Für das Sprachmodell fehlt der Schlüssel. Entsperre KeePass oder lege ihn in den Einstellungen unter „Berater“ ab.");
        }
        return new Offer(model, price, "");
    }

    @Override public Reply ask(Question question, BooleanSupplier cancelled) {
        Access now = access.get();
        if (now == null || now.baseUrl().isEmpty() || now.model().isEmpty()) throw new AdvisorModelException("Es ist noch kein Sprachmodell eingerichtet.");
        ProviderCall call = new ProviderCall("background", model(now, question.thorough()),
                List.of(ModelMessage.system(question.brief()), ModelMessage.user(question.material())), List.of(), OutputFormat.text(),
                ThinkingMode.OFF, ThinkingMode.DEFAULT, null, question.answerTokens(), 0, null, null, OpenAiCompatibleAdvisorModel.polled(cancelled));
        try {
            ProviderCompletion answer = OpenAiCompatibleAdvisorModel.provider(now, 2, OpenAiCompatibleModelProvider.PLAIN).chat(now.baseUrl(), call, new ProviderStream() {
                @Override public void onThinkingDelta(String delta) {
                }

                @Override public void onContentDelta(String delta) {
                }
            });
            return new Reply(answer.getContent().strip(), answer.getUsage().getPromptTokens(), answer.getUsage().getOutputTokens(), answer.getUsage().getCost());
        } catch (ProviderException failure) {
            throw new AdvisorModelException(OpenAiCompatibleAdvisorModel.explain(failure, now));
        }
    }

    /** What a model of the service in use charges; blocks when the list has to be fetched. */
    public ModelPrice price(Access access, String model) {
        return prices.of(access.baseUrl(), model);
    }

    private static String model(Access access, boolean thorough) {
        return thorough && !access.workModel().isEmpty() ? access.workModel() : access.model();
    }
}
