package demo.ui.fx.panel;

/**
 * What a tab takes along from one window to another ({@link WorkspacePanel#leave}): its content as it is, so that the user
 * finds it as he has left it and nobody is asked for it again. Only the windows of its kind know what is in it.
 */
public interface Luggage extends AutoCloseable {
    /** For one that does not arrive anywhere. */
    @Override void close();
}
