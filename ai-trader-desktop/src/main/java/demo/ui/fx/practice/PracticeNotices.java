package demo.ui.fx.practice;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeEvent;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import javafx.application.Platform;

import java.time.Clock;
import java.time.Instant;

/** Tells the user what happened in the own practice accounts: an execution, an expired order, a dividend. */
final class PracticeNotices {
    private PracticeNotices() {
    }

    static Subscription follow(PracticeDesk desk, Notifications notifications, Clock clock) {
        return desk.broker().onEvent(event -> {
            // A model account is somebody else's; whoever trades there reports it.
            if (desk.own(event.account())) notifications.tell(notice(desk, event, clock.instant()));
        });
    }

    static Notice notice(PracticeDesk desk, PracticeEvent event, Instant now) {
        // What was caught up after a start happened earlier than it is told.
        Instant time = event.booking().map(PracticeBooking::time).filter(booked -> booked.isBefore(now)).orElse(now);
        String about = event.booking().map(PracticeBooking::id).or(() -> event.order().map(PracticeOrder::id)).orElse(event.instrument().id());
        return new Notice("practice:" + event.account().value() + ":" + event.kind() + ":" + about, Notice.Kind.ORDER,
                PracticeWords.headline(event), PracticeWords.details(event, desk.broker()), event.instrument(), time,
                () -> Platform.runLater(() -> {
                    desk.choose(event.account());
                    desk.showDepot();
                }));
    }
}
