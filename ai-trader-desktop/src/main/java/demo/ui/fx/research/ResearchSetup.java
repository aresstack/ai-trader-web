package demo.ui.fx.research;

import com.aresstack.aitrader.adapter.comdirect.ComdirectConnection;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import demo.ui.fx.workspace.DesktopContext;

import java.nio.file.Path;

/**
 * Everything a research feature gets when it is installed.
 *
 * @param environment mode, clock and worker; take the time from its clock only
 * @param directory   the feature's data lives below this directory, in a folder of its own
 * @param context     the services of the desktop, including the trading desk
 * @param connection  the broker connection, for the feature's own comdirect readers
 * @param services    provide the feature's services here and look up those of other features
 * @param views       register the feature's panels and briefing sections here
 */
public record ResearchSetup(TradingEnvironment environment, Path directory, DesktopContext context,
                            ComdirectConnection connection, ResearchServices services, ResearchViews views) {
    /**
     * The tools of the advisors and of assistants outside the application. A feature registers its own ones here
     * when it is installed, so the start of the program knows none of them.
     */
    public DeskToolbox tools() {
        return services.find(DeskToolbox.class).orElseGet(() -> {
            DeskToolbox toolbox = new DeskToolbox();
            services.provide(DeskToolbox.class, toolbox);
            return toolbox;
        });
    }

    /** The folder of one feature below the research directory, e.g. {@code folder("screener")}. */
    public Path folder(String feature) {
        return directory.resolve(feature);
    }
}
