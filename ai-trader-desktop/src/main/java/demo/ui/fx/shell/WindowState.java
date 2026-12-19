package demo.ui.fx.shell;

/** How a free-floating window of the active perspective presents itself to the user right now. */
public enum WindowState {
    /** Top-most docked window, or an undocked window whose stage has the focus. */
    FOCUSED("Aktiv"),
    /** On screen and mostly uncovered. */
    VISIBLE("Sichtbar"),
    /** On screen but mostly hidden behind other windows. */
    COVERED("Verdeckt"),
    /** Parked in the status bar. */
    MINIMIZED("Minimiert");

    private final String label;

    WindowState(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
