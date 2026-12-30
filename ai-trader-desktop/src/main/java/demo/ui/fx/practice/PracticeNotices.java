package demo.ui.fx.practice;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeEvent;
import com.aresstack.aitrader.application.trading.OrderSubmission;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import javafx.application.Platform;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Function;

/** Tells the user what happened in the own practice accounts: an execution, an expired order, a dividend, an order that waits. */
final class PracticeNotices {
    private PracticeNotices() {
    }

    /** @param offered what can be done about an event right in its notice; empty for nothing */
    static Subscription follow(PracticeDesk desk, Notifications notifications, Function<PracticeEvent, Optional<Notice.Action>> offered, Clock clock) {
        return desk.broker().onEvent(event -> {
            // A model account is somebody else's; whoever trades there reports it.
            if (!desk.own(event.account())) return;
            Notice notice = notice(desk, event, clock.instant());
            notifications.tell(offered.apply(event).map(notice::offering).orElse(notice));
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

    /**
     * What is said in passing about an order whose ticket closed with it: that it waits, and for what. Whatever has
     * already become of it is told as an event.
     */
    static Optional<Notice> waiting(PracticeDesk desk, OrderSubmission result, Instant now) {
        AccountId account = result.preview().account();
        return PracticeWords.order(result, desk.broker()).filter(PracticeOrder::working)
                .flatMap(order -> desk.broker().instrument(order.terms().listing().instrumentId()).map(instrument ->
                        new Notice("practice:" + account.value() + ":WAITING:" + order.id(), Notice.Kind.INFO,
                                "Übung: Order für " + instrument.name() + " wartet", PracticeWords.waiting(order), instrument, now,
                                () -> Platform.runLater(() -> {
                                    desk.choose(account);
                                    desk.showOrders();
                                }))));
    }
}
