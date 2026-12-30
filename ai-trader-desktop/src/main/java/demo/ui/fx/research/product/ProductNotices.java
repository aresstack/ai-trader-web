package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.product.ProductHint;
import com.aresstack.aitrader.application.product.ProductWatch;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.present.Stagehand;
import javafx.application.Platform;

import java.time.Clock;
import java.util.Objects;

/** Turns what there is to say about the user's products into notices; a click on one shows how the product stands. */
final class ProductNotices implements ProductWatch.Voice {
    private final Notifications notifications;
    private final ProductDesk desk;
    private final Clock clock;

    ProductNotices(Notifications notifications, ProductDesk desk, Clock clock) {
        this.notifications = Objects.requireNonNull(notifications, "notifications");
        this.desk = Objects.requireNonNull(desk, "desk");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override public void tell(ProductHint hint) {
        Instrument product = hint.products().size() == 1 ? hint.products().getFirst().instrument() : null;
        Runnable place = product == null ? () -> Stagehand.get().open(PanelKind.PORTFOLIO, null)
                : () -> Platform.runLater(() -> ProductCard.beside(desk, product));
        // Without a buyer the user has to act now; the rest can be read later behind the bell.
        Notice.Kind kind = hint.topic() == ProductHint.Topic.QUOTES ? Notice.Kind.PROBLEM : Notice.Kind.NEWS;
        notifications.tell(new Notice(hint.id(), kind, hint.title(), hint.text(), product, clock.instant(), place).saying(hint.spoken()));
    }

    @Override public void settle(String id) {
        notifications.settle(id);
    }
}
