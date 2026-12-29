package demo.ui.fx.assistant;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

import java.util.prefs.Preferences;

/**
 * How the advisors appear in the conversation: as their still portrait or as a figure drawn in real time. The
 * user's choice, kept between starts and effective at once in every open conversation. The figure is the default;
 * {@code -Daitrader.advisor.figure=false} starts with the portrait where nothing has been chosen yet. Where a
 * computer cannot draw the figure, the portrait appears by itself.
 */
public enum AdvisorLook {
    PORTRAIT("Porträt"),
    FIGURE("3D-Figur");

    private static final String KEY = "advisor.look";
    private static final ObjectProperty<AdvisorLook> CHOSEN = new SimpleObjectProperty<>(stored());

    private final String label;

    AdvisorLook(String label) {
        this.label = label;
    }

    @Override public String toString() {
        return label;
    }

    /** The current choice; change it on the FX thread. Listeners hear the change at once. */
    public static ObjectProperty<AdvisorLook> chosen() {
        return CHOSEN;
    }

    /** Sets and keeps the choice. */
    public static void choose(AdvisorLook look) {
        AdvisorLook next = look == null ? FIGURE : look;
        try {
            Preferences.userNodeForPackage(AdvisorLook.class).put(KEY, next.name());
        } catch (RuntimeException e) {
            // The choice then holds until the program ends.
        }
        CHOSEN.set(next);
    }

    private static AdvisorLook stored() {
        AdvisorLook start = "false".equalsIgnoreCase(System.getProperty("aitrader.advisor.figure")) ? PORTRAIT : FIGURE;
        try {
            return valueOf(Preferences.userNodeForPackage(AdvisorLook.class).get(KEY, start.name()));
        } catch (RuntimeException unreadable) {
            return start;
        }
    }
}
