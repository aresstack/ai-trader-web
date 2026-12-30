package demo.ui.fx.workspace;

/**
 * The perspective in front. A feature that offers something in every window, e.g. in the right-click menu of a
 * security, acts there; it takes this from the shared services at the moment of the click.
 */
@FunctionalInterface
public interface ActiveDesk {
    FxWorkspace get();
}
