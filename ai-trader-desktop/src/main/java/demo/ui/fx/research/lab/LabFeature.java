package demo.ui.fx.research.lab;

import com.aresstack.aitrader.adapter.browser.BrowserChoice;
import com.aresstack.aitrader.adapter.python.BrowserPythonRoom;
import com.aresstack.aitrader.application.python.Calculations;
import com.aresstack.aitrader.application.python.PythonLook;
import com.aresstack.aitrader.application.python.PythonRoom;
import com.aresstack.aitrader.application.python.PythonTools;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import demo.ui.fx.DemoMode;
import demo.ui.fx.informer.CompanyDesk;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.theme.ThemeManager;

import java.time.Clock;
import java.time.ZoneId;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Entry point of the research advisor's workbench: Python on the program's data. Which way Python runs is decided here
 * and nowhere else, everything else knows only the {@link PythonRoom}.
 */
public final class LabFeature {
    private static final Logger LOG = Logger.getLogger(LabFeature.class.getName());

    private LabFeature() {
    }

    public static void install(ResearchSetup setup) {
        Clock clock = setup.environment().clock().withZone(ZoneId.systemDefault());
        boolean outside = !DemoMode.active();
        Function<String, Optional<SecurityFundamentals>> bySymbol = outside
                ? symbol -> MarketIntel.get().companyReports().bySymbol(symbol) : symbol -> Optional.empty();
        LabData data = new LabData(setup.context(), setup.services(), CompanyDesk.lookup(setup.context(), outside), bySymbol, clock);
        install(setup, new BrowserPythonRoom(() -> BrowserChoice.get().current(), data), clock);
    }

    static Calculations install(ResearchSetup setup, PythonRoom room, Clock clock) {
        AtomicInteger width = new AtomicInteger(PythonLook.DARK.width());
        Calculations calculations = new Calculations(room, new CalculationFiles(setup.folder("lab")), clock,
                () -> (ThemeManager.get().dark() ? PythonLook.DARK : PythonLook.LIGHT).withWidth(width.get()));
        // Closed with the other research services when the application ends.
        setup.services().provide(Calculations.class, calculations);
        PythonTools.register(setup.tools(), calculations, LabFeature::show);
        LabMarkets markets = new LabMarkets(setup.services());
        AskLab ask = new AskLab();
        ask.register(setup.services());
        setup.views().panel(PanelKind.LAB, (state, context, workspace) -> new LabPanel(calculations, width::set, markets, ask, context, workspace));
        return calculations;
    }

    /** The user watches what an advisor calculates; a window that does not open is no reason not to calculate. */
    private static void show() {
        try {
            Stagehand.get().open(PanelKind.LAB, null);
        } catch (RuntimeException failure) {
            LOG.log(Level.FINE, "Das Fenster Forschungslabor ließ sich nicht öffnen.", failure);
        }
    }
}
