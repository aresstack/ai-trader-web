package demo.ui.fx.research.daily;

import demo.ui.fx.ui.MenuTips;
import javafx.application.Platform;
import javafx.scene.control.MenuItem;

import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * An entry of a menu that costs credit. It can be chosen only while its price stands on it, so nobody pays before they
 * know how much: as long as the price is looked up, and when nobody can say it, the entry is greyed out and says why.
 */
public final class PaidItem extends MenuItem {
    /**
     * @param words    what it costs, e.g. "höchstens 2 US-Cent"; empty when nobody knows
     * @param obstacle why it cannot be had right now, a sentence for the user; empty when it can
     */
    public record Price(String words, String obstacle) {
    }

    private static final Logger LOG = Logger.getLogger(PaidItem.class.getName());
    private static final String AGAIN = "Öffne das Menü noch einmal.";

    private final String name;
    private final String meaning;
    /** The question whose answer counts; what was asked before it comes too late. */
    private Object asked;

    /**
     * @param name    what the user gets, e.g. "Von den Beratern"
     * @param meaning what the money is spent on, for the tooltip
     */
    public PaidItem(String id, String name, String meaning) {
        this.name = name;
        this.meaning = meaning;
        setId(id);
        forget();
    }

    /**
     * Looks up what it costs. Asked whenever the menu opens, because the price hangs on the model that is chosen and on what is on the page.
     *
     * @param look may take its time and may fail
     */
    public void price(Executor worker, Supplier<Price> look) {
        Object question = new Object();
        asked = question;
        shut(name + ", Preis wird ermittelt …", "Wählbar, sobald der Preis dasteht.");
        worker.execute(() -> {
            Price found;
            try {
                found = look.get();
            } catch (RuntimeException failure) {
                LOG.log(Level.WARNING, "Nobody knows what \"" + name + "\" costs.", failure);
                found = new Price("", "");
            }
            Price price = found;
            Platform.runLater(() -> {
                if (question == asked) show(price);
            });
        });
    }

    /** What the price was asked for is no longer there. */
    public void forget() {
        asked = null;
        shut(name, "Der Preis fehlt noch. " + AGAIN);
    }

    private void show(Price price) {
        if (!price.obstacle().isEmpty()) shut(name, price.obstacle());
        else if (price.words().isEmpty()) shut(name, "Was das kostet, lässt sich gerade nicht feststellen. " + AGAIN);
        else {
            setText(name + ", " + price.words());
            MenuTips.tip(this, meaning);
            setDisable(false);
        }
    }

    private void shut(String text, String reason) {
        setText(text);
        MenuTips.tip(this, reason);
        setDisable(true);
    }
}
