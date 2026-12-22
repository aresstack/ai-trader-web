package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A cost answer is valid for exactly the parameters, listing and account it was asked for. */
class CostInquiryTest {
    private static final Listing STUTTGART = new Listing(new ListingId("TEST-P.TESTS"), "TEST-P", "TESTS", "Test S", "EUR", BigDecimal.ONE);
    private static final Listing OTHER_VENUE = new Listing(new ListingId("TEST-P.TESTF"), "TEST-P", "TESTF", "Test F", "EUR", BigDecimal.ONE);
    private static final Listing OTHER_PAPER = new Listing(new ListingId("TEST-Q.TESTS"), "TEST-Q", "TESTS", "Test S", "EUR", BigDecimal.ONE);

    /** A broker that answers when the test says so, even after the request was closed. */
    private static final class LateBroker implements OrderCostPort {
        final List<Runnable> answers = new ArrayList<>();
        int closed;

        @Override public Optional<String> incompatibility(OrderDraft draft) {
            return Optional.empty();
        }

        @Override public Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate, Consumer<Throwable> onError) {
            answers.add(() -> onEstimate.accept(CostInquiryTest.estimate(draft)));
            return () -> closed++;
        }

        void answerAll() {
            List<Runnable> due = List.copyOf(answers);
            answers.clear();
            due.forEach(Runnable::run);
        }
    }

    private final LateBroker broker = new LateBroker();
    private final AtomicLong generation = new AtomicLong(1);
    private final GuardedOrderCosts guarded = new GuardedOrderCosts(broker, generation::get);
    private final List<CostInquiry.View> views = new ArrayList<>();
    private final CostInquiry inquiry = new CostInquiry(guarded, views::add);

    @Test
    void answerForTheCurrentParametersIsConfirmed() {
        inquiry.request(draft(STUTTGART, "500", "2.12"));
        assertEquals(CostInquiry.Status.PENDING, inquiry.view().status());
        broker.answerAll();
        assertEquals(CostInquiry.Status.CONFIRMED, inquiry.view().status());
        assertTrue(inquiry.view().estimate().isPresent());
    }

    @Test
    void changedParameterInvalidatesAtOnceNotWhenTheNewAnswerArrives() {
        inquiry.request(draft(STUTTGART, "500", "2.12"));
        broker.answerAll();

        inquiry.invalidate();

        assertEquals(CostInquiry.Status.NONE, inquiry.view().status());
        assertTrue(inquiry.view().estimate().isEmpty(), "the old cost information is gone immediately");
    }

    @Test
    void lateAnswerForOtherQuantityVenueOrPaperNeverBecomesCurrent() {
        for (OrderDraft changed : List.of(draft(STUTTGART, "400", "2.12"), draft(STUTTGART, "500", "2.13"),
                draft(OTHER_VENUE, "500", "2.12"), draft(OTHER_PAPER, "500", "2.12"))) {
            views.clear();
            inquiry.request(draft(STUTTGART, "500", "2.12"));
            Runnable late = broker.answers.remove(0);
            inquiry.request(changed);
            late.run();
            assertEquals(CostInquiry.Status.PENDING, inquiry.view().status());
            broker.answerAll();
            CostEstimate current = inquiry.view().estimate().orElseThrow();
            assertEquals(OrderCostKey.of(changed), OrderCostKey.of(current.draft()));
            assertEquals(1, views.stream().filter(view -> view.status() == CostInquiry.Status.CONFIRMED).count());
        }
        assertEquals(7, broker.closed, "every superseded request was closed at the broker");
    }

    @Test
    void answerAfterAnAccountChangeOrReconnectIsDropped() {
        inquiry.request(draft(STUTTGART, "500", "2.12"));
        generation.incrementAndGet();
        broker.answerAll();

        assertEquals(CostInquiry.Status.PENDING, inquiry.view().status());
        assertEquals(1, guarded.discarded());
    }

    @Test
    void answerForADifferentDraftThanAskedIsDropped() {
        List<CostEstimate> received = new ArrayList<>();
        OrderCostPort confused = new OrderCostPort() {
            @Override public Optional<String> incompatibility(OrderDraft draft) {
                return Optional.empty();
            }

            @Override public Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate, Consumer<Throwable> onError) {
                onEstimate.accept(CostInquiryTest.estimate(draft(STUTTGART, "999", "2.12")));
                return () -> { };
            }
        };
        new GuardedOrderCosts(confused, generation::get).estimate(draft(STUTTGART, "500", "2.12"), received::add, failure -> { });
        assertTrue(received.isEmpty());
    }

    @Test
    void unconfirmedContractIsReportedNotAsked() {
        CostInquiry unavailable = new CostInquiry(new GuardedOrderCosts(OrderCostPort.unavailable("Vertrag nicht bestätigt."), generation::get), null);
        unavailable.request(draft(STUTTGART, "500", "2.12"));
        assertEquals(CostInquiry.Status.UNAVAILABLE, unavailable.view().status());
        assertEquals("Vertrag nicht bestätigt.", unavailable.view().note());
    }

    private static OrderDraft draft(Listing listing, String quantity, String limit) {
        return new OrderDraft(listing, OrderDraft.Side.SELL, OrderDraft.Type.LIMIT, new BigDecimal(quantity), new BigDecimal(limit), null, null);
    }

    private static CostEstimate estimate(OrderDraft draft) {
        return new CostEstimate(draft, Optional.of(draft.quantity().multiply(draft.limit())), "EUR", "EUR", Optional.empty(),
                List.of(new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "Test", new BigDecimal("3.90"), "EUR")), Instant.EPOCH);
    }
}
