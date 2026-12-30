package demo.ui.fx.research.today;

import demo.ui.fx.DemoDesk;
import demo.ui.fx.toolwindow.Icons;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The invitations of the very first start: each one goes once it is of no use any more. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WelcomeViewTest {
    private final List<String> done = new ArrayList<>();

    @Test void anInvitationGoesOnceItIsTakenOrClosedAndTheLoginOnceItHasWorked() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        DemoDesk.onFx(() -> {
            WelcomeView view = new WelcomeView(List.of(invitation("Bei comdirect anmelden", true), invitation("Mit dem Übungskonto beginnen", false),
                    invitation("Rundgang mit dem Berater", false)), () -> done.add("changed"));
            assertEquals(List.of("Bei comdirect anmelden", "Mit dem Übungskonto beginnen", "Rundgang mit dem Berater"), offered(view));

            // The login may fail or be called off, so its invitation waits for the result.
            press(view, "Bei comdirect anmelden");
            assertEquals(List.of("Bei comdirect anmelden"), done);
            assertTrue(view.offersSignIn());

            press(view, "Mit dem Übungskonto beginnen");
            assertEquals(List.of("Bei comdirect anmelden", "changed", "Mit dem Übungskonto beginnen"), done);
            assertEquals(List.of("Bei comdirect anmelden", "Rundgang mit dem Berater"), offered(view));

            view.signedIn();
            assertFalse(view.offersSignIn());
            assertEquals(List.of("Rundgang mit dem Berater"), offered(view));

            ((Button) view.lookup(".icon-button")).fire();
            assertFalse(view.any());
            assertFalse(done.contains("Rundgang mit dem Berater"), "closing is not accepting");
            assertTrue(view.getChildrenUnmodifiable().isEmpty());
            return null;
        });
    }

    private WelcomeView.Invitation invitation(String title, boolean signIn) {
        return new WelcomeView.Invitation(Icons.PLUG, title, "etwas davon haben", signIn, () -> done.add(title));
    }

    private static List<String> offered(WelcomeView view) {
        return view.getChildrenUnmodifiable().stream().filter(node -> node.getStyleClass().contains("invitation")).map(node -> ((Button) node).getText()).toList();
    }

    private static void press(WelcomeView view, String title) {
        for (Node node : List.copyOf(view.getChildrenUnmodifiable())) if (node instanceof Button button && title.equals(button.getText())) button.fire();
    }
}
