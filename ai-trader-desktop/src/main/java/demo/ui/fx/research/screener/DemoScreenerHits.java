package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.finviz.screener.FinvizScreener;
import com.aresstack.aitrader.application.research.screener.Screeners;
import demo.ui.fx.DemoMode;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * In demo mode the pullback profile starts with an invented hit list, taken over the same way a
 * table the user copied would be. The symbols are those of the demo companies; no provider is
 * asked. A list that already exists is left alone.
 */
final class DemoScreenerHits {
    private static final Logger LOG = Logger.getLogger(DemoScreenerHits.class.getName());
    static final String TABLE = "No.\tTicker\tMarket Cap\tDividend\tROE\tDebt/Eq\tOper M\tEarnings\tPrice\tChange\tVolume\n"
            + "1\tDMC\t12.40B\t2.10%\t18.20%\t0.62\t21.40%\t-\t61.20\t-4.00%\t3,050,000\n"
            + "2\tDME\t8.75B\t3.40%\t11.60%\t1.10\t28.90%\t-\t44.80\t-2.60%\t2,410,000\n"
            + "3\tDMH\t5.30B\t1.20%\t15.10%\t0.45\t17.30%\t-\t27.35\t-3.10%\t2,180,000\n";

    private DemoScreenerHits() {
    }

    static void install(Screeners screeners) {
        if (!DemoMode.active()) return;
        try {
            if (screeners.latest(FinvizScreener.PULLBACK_ID).isPresent()) return;
            screeners.profile(FinvizScreener.PULLBACK_ID).ifPresent(profile -> {
                Screeners.Outcome outcome = screeners.importTable(profile, TABLE, false);
                if (!outcome.accepted()) LOG.warning("Demo-Trefferliste nicht übernommen: " + outcome.message());
            });
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "Demo-Trefferliste konnte nicht angelegt werden.", failure);
        }
    }
}
