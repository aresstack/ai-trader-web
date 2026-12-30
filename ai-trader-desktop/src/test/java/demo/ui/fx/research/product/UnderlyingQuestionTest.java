package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** What the user is asked about a product whose underlying nobody could tell. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class UnderlyingQuestionTest {
    private static final Instrument ORDINARY = instrument("A", "Demo AG Stämme", "Aktie");
    private static final Instrument PREFERRED = instrument("B", "Demo AG Vorzüge", "Aktie");
    private static final ProductLink CALL = ProductLink.searching(instrument("C", "Demo Call", "Optionsschein"));
    private static final ProductLink PUT = ProductLink.searching(instrument("P", "Demo Put", "Optionsschein"));

    /** What was answered, one after the other: product and share. */
    private final List<String> answers = new ArrayList<>();

    @BeforeAll static void toolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started it.
        }
    }

    private final ProductLinks links = new ProductLinks() {
        @Override public ProductLink find(Instrument instrument) { return ProductLink.itself(instrument); }
        @Override public ProductLink focus(Instrument instrument) { return find(instrument); }
        @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
        @Override public Subscription onChange(Consumer<ProductLink> listener) { return () -> { }; }
        @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
        @Override public void choose(Instrument product, Instrument underlying) { answers.add(product.id() + " " + underlying.id()); }
    };

    private static Instrument instrument(String id, String name, String type) {
        return new Instrument(id, name, "", "EUR", "", "", null, List.of("X"), "", type, "");
    }

    @Test @SuppressWarnings("unchecked") void theAnswerForOneProductIsNoneForTheNext() throws Exception {
        onFx(() -> {
            UnderlyingQuestion question = new UnderlyingQuestion(links, new MarketOverview(query -> List.of(), one -> List.of(), null, null, List::of), Runnable::run, "test");
            new Scene(question);
            ComboBox<Instrument> choice = (ComboBox<Instrument>) question.lookup("#test-choice");
            question.show(CALL.between(List.of(ORDINARY, PREFERRED)));
            // Only with its skin a list tells that something was chosen.
            question.applyCss();
            assertTrue(choice.isVisible());
            choice.setValue(ORDINARY);
            question.show(CALL.to(ORDINARY, Optional.empty()));
            assertFalse(question.isVisible(), "answered");

            question.show(PUT.between(List.of(ORDINARY, PREFERRED)));
            assertTrue(choice.isVisible());
            assertNull(choice.getValue(), "nobody has answered for the put yet");
            assertEquals(List.of("C A"), answers);
            choice.setValue(ORDINARY);
            assertEquals(List.of("C A", "P A"), answers, "the same share can be the answer again");

            // The same product read once more: what the user has just opened stays as it is.
            question.show(PUT.between(List.of(ORDINARY, PREFERRED)));
            assertEquals(ORDINARY, choice.getValue());
            question.close();
            return null;
        });
    }
}
