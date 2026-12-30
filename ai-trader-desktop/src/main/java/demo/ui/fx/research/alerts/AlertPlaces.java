package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.conditions.AnalystCondition;
import com.aresstack.aitrader.domain.alerts.conditions.DateCondition;
import com.aresstack.aitrader.domain.alerts.conditions.InsiderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.NewsCondition;
import com.aresstack.aitrader.domain.alerts.conditions.OrderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ScreenerCondition;
import demo.ui.fx.present.Stagehand;

import java.util.concurrent.Executor;
import java.util.function.Predicate;

/** Where a click on an alarm leads: to the chart of its security, or to the window that shows what it waited for. */
final class AlertPlaces implements AlertNotices.Places {
    private static final System.Logger LOG = System.getLogger(AlertPlaces.class.getName());
    /** In front of the key of a reminder the event calendar has set. */
    private static final String EVENT = "event:";

    private final Executor worker;
    private final Predicate<PanelKind> offered;

    /** @param offered whether the program has a window of this kind */
    AlertPlaces(Executor worker, Predicate<PanelKind> offered) {
        this.worker = worker;
        this.offered = offered;
    }

    @Override public Runnable of(Alert alert) {
        PanelKind kind = kind(alert);
        if (kind != null && offered.test(kind)) return open(kind, kind.instrumentBound() ? alert.instrument() : null);
        Runnable chart = chart(alert.instrument());
        return chart != null ? chart : list();
    }

    @Override public Runnable list() {
        return offered.test(PanelKind.ALERTS) ? open(PanelKind.ALERTS, null) : null;
    }

    /** The chart of a security; null without one. */
    Runnable chart(Instrument instrument) {
        return instrument == null ? null : open(PanelKind.CHART, instrument);
    }

    /** Null for the chart. */
    private static PanelKind kind(Alert alert) {
        if (alert.key().startsWith(EVENT)) return PanelKind.EVENT_CALENDAR;
        return switch (alert.condition().kind()) {
            case NewsCondition.KIND -> PanelKind.NEWS;
            case InsiderCondition.KIND -> PanelKind.INSIDER_TRADES;
            case AnalystCondition.KIND -> PanelKind.ANALYSTS;
            case DateCondition.KIND -> PanelKind.EVENT_CALENDAR;
            case ScreenerCondition.KIND -> PanelKind.SCREENER;
            case OrderCondition.KIND -> PanelKind.PORTFOLIO;
            default -> null;
        };
    }

    /** Opening waits for the window, so it never happens on the thread that draws it. */
    private Runnable open(PanelKind kind, Instrument instrument) {
        return () -> worker.execute(() -> {
            try {
                Stagehand.get().open(kind, instrument);
            } catch (RuntimeException unopened) {
                LOG.log(System.Logger.Level.WARNING, "Fenster „" + kind.label() + "“ nicht geöffnet", unopened);
            }
        });
    }
}
