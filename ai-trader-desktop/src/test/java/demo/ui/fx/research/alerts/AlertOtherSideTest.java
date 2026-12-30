package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.AlertText;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.text.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** An alarm on a warrant says where the share stands then, one on the share what the user's own warrants are worth. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AlertOtherSideTest {
    @TempDir(cleanup = CleanupMode.NEVER) Path home;
    private DemoDesk desk;

    @AfterEach void close() throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
        if (desk != null) desk.close();
    }

    @Test void anAlarmSaysWhatItMeansOnTheOtherSide() throws Exception {
        desk = DemoDesk.open(home);
        Instrument warrant = desk.instrument("DEMO-DC1");
        AlertInput strip = open(warrant);
        await("where the share stands then", () -> hint(strip).matches("Noch .+ %, Aktie dann bei etwa [0-9,]+ €"));
        String before = hint(strip);
        price(strip, desk.price(warrant).multiply(new BigDecimal("0.8")));
        await("another price, another one of the share", () -> hint(strip).contains("Aktie dann bei etwa") && !hint(strip).equals(before));
        picture("alert-other-product.png");

        Instrument share = desk.instrument("DEMO-A");
        // The strip is as it opens: whoever changes the look of the program has none open.
        onFx(() -> {
            ThemeManager.get().preview(Theme.DARK);
            return null;
        });
        AlertInput own = open(share);
        await("what both products are worth then", () -> hint(own).matches("Noch .+ %, Discount-Call dann etwa [0-9,]+ €, Turbo Long etwa [0-9,]+ €"));
        picture("alert-other-share.png");
        assertTrue(onFx(() -> {
            Label hint = (Label) own.lookup("#alert-hint");
            return hint.lookup(".text") instanceof Text drawn && drawn.getText().replaceAll("\\s+", " ").equals(hint.getText())
                    && own.getScene().getWindow().getHeight() >= own.getHeight() && hint.getHeight() + 1 >= hint.prefHeight(hint.getWidth());
        }), "nothing of it is cut");
        // Below its barrier nothing is left of a knock-out.
        price(own, new BigDecimal("85"));
        await("the knock-out ends on the way there", () -> hint(own).endsWith("Turbo Long wertlos"));

        AlertInput plain = open(desk.instrument("DEMO-B"));
        await("a price is proposed", () -> hint(plain).startsWith("Noch "));
        assertTrue(hint(plain).endsWith("%"), hint(plain));
    }

    private AlertInput open(Instrument instrument) throws Exception {
        AlertActions actions = desk.services().find(AlertActions.class).orElseThrow();
        onFx(() -> {
            actions.open(desk.stage().getScene().getRoot(), 500, 250, instrument, null, null);
            return null;
        });
        return onFx(actions::showing);
    }

    private static String hint(AlertInput strip) throws Exception {
        return onFx(() -> ((Label) strip.lookup("#alert-hint")).getText());
    }

    private static void price(AlertInput strip, BigDecimal price) throws Exception {
        onFx(() -> {
            ((TextField) strip.lookup("#alert-price")).setText(AlertText.price(price.setScale(2, RoundingMode.HALF_UP)));
            return null;
        });
    }

    private static void picture(String name) throws Exception {
        Thread.sleep(400);
        onFx(() -> {
            UiPreview.screen(name);
            return null;
        });
    }
}
