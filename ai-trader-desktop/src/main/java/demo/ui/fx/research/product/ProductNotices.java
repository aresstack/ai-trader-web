package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.product.ProductHint;
import com.aresstack.aitrader.application.product.ProductHint.Topic;
import com.aresstack.aitrader.application.product.ProductWatch;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.present.Stagehand;
import javafx.application.Platform;

import java.time.Clock;
import java.util.Objects;

/**
 * Turns what there is to say about the user's products into notices. A click on one shows how the product stands, and
 * where its time runs out a button leads to what could take its place.
 */
final class ProductNotices implements ProductWatch.Voice {
    private final Notifications notifications;
    private final ResearchServices services;
    private final Clock clock;

    ProductNotices(Notifications notifications, ResearchServices services, Clock clock) {
        this.notifications = Objects.requireNonNull(notifications, "notifications");
        this.services = Objects.requireNonNull(services, "services");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override public void tell(ProductHint hint) {
        Instrument product = hint.products().size() == 1 ? hint.products().getFirst().instrument() : null;
        Runnable place = product == null ? () -> Stagehand.get().open(PanelKind.PORTFOLIO, null) : () -> card(product, false);
        // Without a buyer the user has to act now; the rest can be read later behind the bell.
        Notice.Kind kind = hint.topic() == Topic.QUOTES ? Notice.Kind.PROBLEM : Notice.Kind.NEWS;
        Notice notice = new Notice(hint.id(), kind, hint.title(), hint.text(), product, clock.instant(), place).saying(hint.spoken());
        boolean timeRunsOut = hint.topic() == Topic.EXPIRY || hint.topic() == Topic.DECAY;
        notifications.tell(product != null && timeRunsOut ? notice.offering(Notice.Action.of("Wechseln", () -> card(product, true))) : notice);
    }

    private void card(Instrument product, boolean successors) {
        Platform.runLater(() -> ProductCard.beside(services, product, successors));
    }

    @Override public void settle(String id) {
        notifications.settle(id);
    }
}
