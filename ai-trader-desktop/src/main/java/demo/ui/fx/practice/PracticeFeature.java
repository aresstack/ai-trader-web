package demo.ui.fx.practice;

import java.util.Optional;
import demo.ui.fx.research.journal.JournalDesk;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.application.practice.PracticeEvent;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.chart.TradeLayers;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import demo.ui.fx.OrderDesk;
import demo.ui.fx.OrderFlow;
import demo.ui.fx.notify.NoticeCenter;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.stage.Window;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Puts the practice account into the windows: the {@link PracticeDesk} others find in the services, the
 * entries of the right-click menu, the lines in the charts, the notices and the tools of the advisors.
 * What another feature should offer for it and does not is left out.
 */
public final class PracticeFeature implements AutoCloseable {
    private final List<Subscription> subscriptions = new ArrayList<>();

    private PracticeFeature() {
    }

    /**
     * @param orders    the order desk with the counter of the practice accounts
     * @param workspace the workspace on screen
     * @param layers    which of orders and entry prices the charts show
     */
    public static void install(DesktopContext context, PracticeBroker broker, OrderDesk orders, Supplier<FxWorkspace> workspace,
                               Supplier<TradeLayers> layers, Clock clock) {
        ResearchServices services = context.research();
        PracticeFeature feature = new PracticeFeature();
        PracticeDesk desk = new PracticeDesk(broker, context.accountOverview(), workspace, services);
        services.provide(PracticeDesk.class, desk);
        services.provide(PracticeFeature.class, feature);
        Consumer<String> problem = text -> {
            FxWorkspace current = workspace.get();
            if (current != null) current.reportFailure(text);
        };
        services.find(InstrumentActions.class).ifPresent(actions -> PracticeActions.register(desk, actions, context, problem));
        services.find(Notifications.class).ifPresent(notifications ->
                feature.subscriptions.add(PracticeNotices.follow(desk, notifications, event -> diary(services, event), clock)));
        // The cards are installed after this feature, so they are looked for when there is something to say.
        desk.onSent(result -> PracticeNotices.waiting(desk, result, clock.instant()).ifPresent(notice ->
                services.find(NoticeCenter.class).ifPresent(cards -> cards.mention(notice, false))));
        services.find(PriceLines.class).ifPresent(lines -> feature.subscriptions.add(new PracticeLines(desk, context.accountOverview(), layers, lines,
                services.findOr(CurrencyRates.class, CurrencyRates.none()), () -> new OrderFlow(orders, OrderFlow.dialogs(PracticeFeature::window), context.worker(), Platform::runLater, text -> { }), problem)::close));
        services.find(DeskToolbox.class).ifPresent(toolbox ->
                PracticeTools.register(toolbox, desk, context.overview(), context.listingPreference()));
    }

    /** Right after a trade one still knows why: the notice leads to its page in the trading journal. */
    private static Optional<Notice.Action> diary(ResearchServices services, PracticeEvent event) {
        PracticeBooking booking = event.booking().orElse(null);
        JournalDesk journal = services.find(JournalDesk.class).orElse(null);
        if (journal == null || booking == null || booking.kind() != PracticeBooking.Kind.BUY && !booking.kind().removesPieces()) return Optional.empty();
        return Optional.of(Notice.Action.of(booking.kind() == PracticeBooking.Kind.BUY ? "Warum?" : "Was gelernt?",
                () -> journal.latest(event.instrument()).ifPresent(trade -> journal.show(trade.id()))));
    }

    /** The window the user works in. */
    private static Window window() {
        return Window.getWindows().stream().filter(Window::isFocused).findFirst()
                .orElseGet(() -> Window.getWindows().stream().filter(Window::isShowing).findFirst().orElse(null));
    }

    @Override public void close() {
        subscriptions.forEach(Subscription::close);
    }
}
