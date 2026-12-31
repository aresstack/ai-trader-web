package demo.ui.fx.ui;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.stage.Popup;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** The card at an instrument's code: what the code stands for, all numbers whole and ready to copy. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class InstrumentCardTest {
    private static final Instrument SHARE = new Instrument("DEMO-A", "Demo Industrie AG", "", "EUR", "DE000DEMO0A7", "DEMO0A", null, List.of(), "DEMO", "Aktie");
    private static final Instrument WARRANT = new Instrument("DEMO-DC1", "Demo Industrie Discount-Call 78 Juni 2026", "", "EUR",
            "", "DEMO01", null, List.of(), "", "Optionsschein", "Demo-Bank");

    /** Knows nothing about the warrant until {@link #answer}. */
    private static final class Links implements ProductLinks {
        private final List<Consumer<ProductLink>> listeners = new CopyOnWriteArrayList<>();
        private volatile ProductLink warrant = ProductLink.searching(WARRANT);

        private void answer() {
            warrant = warrant.to(SHARE, Optional.empty()).withTerms(new DerivativeTerms(InstrumentRef.of(WARRANT), ProductType.DISCOUNT_CALL, Optional.empty(),
                    "EUR", "EUR", new BigDecimal("78"), new BigDecimal("84"), null, new BigDecimal("0.1"), LocalDate.of(2026, 6, 19), LocalDate.of(2026, 6, 26),
                    null, false, false, "Demo-Bank", Set.of(), "Test", null), Optional.empty(), null);
            listeners.forEach(listener -> listener.accept(warrant));
        }

        @Override public ProductLink find(Instrument instrument) { return instrument == WARRANT ? warrant : ProductLink.itself(instrument); }
        @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
        @Override public Subscription onChange(Consumer<ProductLink> listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }
        @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
        @Override public void choose(Instrument product, Instrument underlying) { }
    }

    private final Links links = new Links();
    private Stage stage;
    private InstrumentCodeLink code;

    @BeforeEach void show() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        onFx(() -> {
            code = new InstrumentCodeLink(() -> { }, links);
            code.show(WARRANT);
            BorderPane page = new BorderPane();
            page.setTop(new HBox(code, new Label(" – Chart")));
            Scene scene = new Scene(page, 260, 60);
            ThemeManager.get().style(scene);
            stage = new Stage();
            stage.setScene(scene);
            stage.show();
            return null;
        });
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            stage.close();
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
    }

    @Test void aWarrantTellsItsTermsAsSoonAsTheyAreKnown() throws Exception {
        mouse(code, MouseEvent.MOUSE_ENTERED);
        await(() -> card() != null);
        assertEquals(List.of("Demo Industrie Discount-Call 78 Juni 2026", "Optionsschein · Demo-Bank", "WKN", "DEMO01"), texts());
        links.answer();
        await(() -> texts().contains("Discount-Call auf Demo Industrie AG, Basispreis 78,00 €, Höchstbetrag ab 84,00 €, läuft bis 19.06.2026"));
        for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
            onFx(() -> {
                card().hide();
                ThemeManager.get().preview(theme);
                return null;
            });
            mouse(code, MouseEvent.MOUSE_ENTERED);
            await(() -> card() != null);
            onFx(() -> {
                UiPreview.write(card().getScene().getRoot(), "instrument-card-" + theme.name().toLowerCase(Locale.ROOT) + ".png");
                return null;
            });
        }
        // With the card goes the question what else becomes known.
        mouse(code, MouseEvent.MOUSE_EXITED);
        await(() -> card() == null);
        assertEquals(0, links.listeners.size());
    }

    @Test void theWholeIsinIsCopiedAndTheCardStaysMeanwhile() throws Exception {
        onFx(() -> {
            code.show(SHARE);
            return null;
        });
        mouse(code, MouseEvent.MOUSE_ENTERED);
        await(() -> card() != null);
        // The part the title may show stands out; nothing is missing.
        assertEquals("DE000" + "DEMO0A" + "7", String.join("", texts().subList(texts().indexOf("ISIN") + 1, texts().size())));
        mouse(code, MouseEvent.MOUSE_EXITED);
        mouse(content(), MouseEvent.MOUSE_ENTERED);
        Thread.sleep(500);
        onFx(() -> {
            ((Button) content().lookup(".instrument-card-copy")).fire();
            return null;
        });
        assertEquals("DE000DEMO0A7", onFx(() -> Clipboard.getSystemClipboard().getString()));
    }

    @Test void atTheEdgeOfTheScreenTheCardIsWholeAndLeavesTheCodeFree() throws Exception {
        var screen = Screen.getPrimary().getVisualBounds();
        onFx(() -> {
            stage.setX(screen.getMaxX() - 60);
            stage.setY(screen.getMaxY() - 50);
            return null;
        });
        await(() -> stage.getX() > screen.getMaxX() - 100 && stage.getY() > screen.getMaxY() - 100);
        mouse(code, MouseEvent.MOUSE_ENTERED);
        await(() -> card() != null);
        onFx(() -> {
            Popup card = card();
            assertTrue(card.getX() + card.getWidth() <= screen.getMaxX(), card.getX() + " + " + card.getWidth());
            assertTrue(card.getY() + card.getHeight() <= code.localToScreen(code.getLayoutBounds()).getMinY(), card.getY() + " + " + card.getHeight());
            return null;
        });
    }

    private Popup card() {
        return (Popup) Window.getWindows().stream().filter(window -> window instanceof Popup && window.isShowing()).findFirst().orElse(null);
    }

    private Node content() throws Exception {
        return onFx(() -> card().getContent().getFirst());
    }

    /** What stands on the card, from top to bottom. */
    private List<String> texts() throws Exception {
        return onFx(() -> labels(content()));
    }

    private static List<String> labels(Node node) {
        if (node instanceof Label label) return List.of(label.getText());
        return node instanceof Parent parent && !(node instanceof Button)
                ? parent.getChildrenUnmodifiable().stream().flatMap(child -> labels(child).stream()).toList() : List.of();
    }

    private static void mouse(Node node, EventType<MouseEvent> type) throws Exception {
        onFx(() -> {
            Event.fireEvent(node, new MouseEvent(type, 3, 3, 0, 0, MouseButton.NONE, 0, false, false, false, false,
                    false, false, false, false, false, false, null));
            return null;
        });
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
        while (!onFx(condition)) {
            assertTrue(System.currentTimeMillis() < deadline, "not in time");
            Thread.sleep(20);
        }
    }

    private static <T> T onFx(Callable<T> work) throws Exception {
        if (Platform.isFxApplicationThread()) return work.call();
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
