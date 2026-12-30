package demo.ui.fx.research.product;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The small view on products of the demo, with the prices, the depot and the valuation of the whole program. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ProductViewTest {
    @TempDir Path home;

    private static Instrument id(String id) {
        return ProductLinks.instrument(new InstrumentRef(id, "", "", ""));
    }

    private static List<String> texts(Node view) {
        return view.lookupAll(".label").stream().filter(Node::isVisible).map(node -> ((Label) node).getText()).toList();
    }

    private static String sentence(ProductView view) {
        return ((Label) view.lookup("#product-sentence")).getText().replace('\u00a0', ' ');
    }

    /** The value behind a name, as the user reads it. */
    private static String fact(ProductView view, String name) {
        List<String> texts = texts(view.lookup(".facts"));
        return texts.contains(name) ? texts.get(texts.indexOf(name) + 1) : null;
    }

    private static TextField field(ProductView view, String name) {
        return (TextField) view.lookup("#product-what-if-" + name);
    }

    private static void beforeThePricesAreThereTheTermsTell(DemoDesk desk, Stage stage, List<ProductView> views) throws Exception {
        ProductLink link = desk.services().find(ProductLinks.class).orElseThrow().await(id("DEMO-OC1"), Duration.ofSeconds(20));
        Holding holding = new Holding(new BigDecimal("400"), Optional.of(new BigDecimal("1.30")));
        LocalDate today = LocalDate.of(2026, 3, 2);
        ProductView view = views.get(1);
        onFx(() -> {
            view.close();
            view.paint(ProductPicture.of(ProductSituation.loading(link, holding, today), null));
            UiPreview.write(stage.getScene().getRoot(), "product-view-loading.png");
            assertEquals("Der Schein läuft noch 18 Tage.", sentence(view));
            assertEquals("20.03.2026", fact(view, "Läuft bis"));
            assertEquals("–", fact(view, "Wert"));
            Label value = (Label) view.lookupAll(".facts .label").stream().filter(node -> ((Label) node).getText().equals("–")).findFirst().orElseThrow();
            assertEquals("Die Kurse werden geladen.", value.getTooltip().getText());
            assertTrue(texts(view).contains("Sucht einen Nachfolger …"), "it is time for one");
            return null;
        });
        Thread.sleep(1500);
        onFx(() -> {
            assertTrue(texts(view).contains("Sucht einen Nachfolger …"), "nobody knows yet what a sale brings, so nothing is compared");
            view.show(link.instrument());
            return null;
        });
        await("the successors with the prices", () -> onFx(() -> view.lookup("#product-comparison") instanceof Label text && text.isVisible() && text.getText().startsWith("Der Wechsel kostet")));
    }

    @Test void itTellsHowProductsStand() throws Exception {
        DemoBroker market = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(Instant.parse("2026-03-02T11:30:00Z"), ZoneOffset.UTC)));
        market.connect();
        Instrument call = market.derivatives().example("DEMO-ARVX", ProductType.CLASSIC_CALL).orElseThrow();
        List<Instrument> products = List.of(id("DEMO-DC1"), id("DEMO-TL1"), call, ProductLinks.instrument(InstrumentRef.ofWkn("DEMO05", "")));
        try (DemoDesk desk = DemoDesk.open(home)) {
            List<ProductView> views = new ArrayList<>();
            Stage stage = onFx(() -> {
                FlowPane page = new FlowPane(12, 12);
                for (Instrument product : products) {
                    ProductView view = ProductView.of(desk.services(), ProductView.Size.FULL);
                    view.setPrefWidth(460);
                    page.getChildren().add(view);
                    view.show(product);
                    views.add(view);
                }
                Stage created = new Stage();
                Scene scene = new Scene(page, 960, 760);
                ThemeManager.get().style(scene);
                created.setScene(scene);
                created.show();
                return created;
            });
            for (ProductView view : views.subList(0, 3)) await("a valuation", () -> onFx(() -> view.situation() != null && view.situation().gap().isEmpty()));
            await("the choice", () -> onFx(() -> views.get(3).lookup("#product-choice").isVisible()));
            for (Theme theme : List.of(Theme.METAL, Theme.DARK)) onFx(() -> {
                ThemeManager.get().preview(theme);
                stage.getScene().getRoot().applyCss();
                stage.getScene().getRoot().layout();
                UiPreview.write(stage.getScene().getRoot(), "product-view-" + theme.name().toLowerCase(Locale.ROOT) + ".png");
                return null;
            });

            onFx(() -> {
                // The demo's depot holds the discount call, so it is about the user's own pieces.
                ProductView held = views.get(0);
                assertTrue(sentence(held).startsWith("Die Aktie darf bis 19. Juni noch "), sentence(held));
                assertTrue(sentence(held).matches(".* fallen, ohne dass du Verlust machst\\. Jeder Tag ohne Bewegung bringt dir etwa 1,\\d\\d €\\."), sentence(held));
                assertEquals("19.06.2026", fact(held, "Läuft bis"));
                assertTrue(fact(held, "Wert").matches("2\\.\\d{3},00 €"), fact(held, "Wert"));
                assertTrue(fact(held, "Gewinn").startsWith("+"), fact(held, "Gewinn"));
                assertNull(fact(held, "Preis"));

                ProductView turbo = views.get(1);
                assertEquals("ohne Ende", fact(turbo, "Laufzeit"));
                assertTrue(fact(turbo, "Knock-out").startsWith("90,00 € (−"), fact(turbo, "Knock-out"));
                assertNull(fact(turbo, "Basispreis"), "the same as the barrier");
                assertNotNull(fact(turbo, "Wert"), "the demo's depot holds it too");
                assertNotNull(fact(views.get(2), "Preis"), "not in the depot");
                assertTrue(texts(views.get(2)).contains("18. Sept."));

                // Asked in one direction and back again.
                ProductView warrant = views.get(2);
                field(warrant, "underlying").setText("520");
                String price = field(warrant, "price").getText();
                assertTrue(price.matches("6,\\d\\d"), price);
                field(warrant, "price").setText("7");
                double needed = Double.parseDouble(field(warrant, "underlying").getText().replace(',', '.'));
                assertTrue(needed > 520 && needed < 560, "" + needed);
                field(warrant, "underlying").setText("");
                assertEquals("", field(warrant, "price").getText());

                // Nobody could tell the underlying; the user says it once.
                ProductView twin = views.get(3);
                assertNull(twin.lookup(".facts"));
                @SuppressWarnings("unchecked") ComboBox<Instrument> choice = (ComboBox<Instrument>) twin.lookup("#product-choice");
                assertEquals(2, choice.getItems().size());
                choice.setValue(choice.getItems().getFirst());
                return null;
            });
            ProductView twin = views.get(3);
            await("the chosen underlying", () -> onFx(() -> twin.situation().link().known() && !twin.lookup("#product-choice").isVisible()));

            onFx(() -> {
                ProductView view = views.get(0);
                view.show(id("DEMO-A"));
                return null;
            });
            await("a share needs no room", () -> onFx(() -> !views.get(0).isManaged()));
            beforeThePricesAreThereTheTermsTell(desk, stage, views);
            onFx(() -> {
                views.forEach(ProductView::close);
                stage.close();
                return null;
            });
        }
    }
}
