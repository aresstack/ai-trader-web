package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** Going from share to share: what was found before is there at once, and the provider is asked only where the user stays. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class FinderReturnTest extends FinderProgram {
    private static final List<String> WATCHED = List.of("DEMO-QNDL", "DEMO-NBSC", "DEMO-LMOD");

    private static FinderDesk shared() {
        return desk.services().find(FinderDesk.class).orElseThrow();
    }

    private static Request request(ProductFinderView view, Instrument share) {
        return shared().request(share, shared().kinds(com.aresstack.aitrader.domain.finder.FinderKind.WARRANTS, share));
    }

    /** What the user sees in the same moment in which he chooses another share. */
    private record Moment(List<ProductRow> lines, String state, boolean settled) {
    }

    private static Moment follow(String panel, Instrument share) throws Exception {
        return in(panel, view -> {
            view.follow(share);
            return new Moment(view.table().lines(), view.bar().stateText(), view.settled());
        });
    }

    @Test void whatWasFoundBeforeIsThereAtOnceAndNobodyIsAsked() throws Exception {
        Instrument one = desk.instrument(SHARE), two = desk.instrument("DEMO-PXMR");
        String panel = open(PanelKind.WARRANTS, one);
        List<ProductRow> before = found(panel);
        String state = in(panel, view -> view.bar().stateText());
        Result answer = in(panel, ProductFinderView::shown);

        Moment gone = follow(panel, two);
        assertTrue(gone.lines().isEmpty() && !gone.settled(), "nothing is known about this share yet");
        List<ProductRow> others = found(panel);
        assertNotEquals(before, others);

        Moment back = follow(panel, one);
        assertEquals(before, back.lines(), "the list is there with the click");
        assertEquals(state, back.state(), "with the time its prices are from");
        assertTrue(back.settled());
        assertSame(answer, in(panel, ProductFinderView::shown), "nothing was asked");
        // Whoever stays sees no search start either, the prices are of this moment.
        Thread.sleep(900);
        assertSame(answer, in(panel, ProductFinderView::shown));
        assertEquals(others, follow(panel, two).lines());
    }

    @Test void whatIsOldIsShownAndAskedForAgain() throws Exception {
        Instrument one = desk.instrument(SHARE), two = desk.instrument("DEMO-VTRY");
        String panel = open(PanelKind.WARRANTS, one);
        List<ProductRow> before = found(panel);
        follow(panel, two);
        found(panel);
        Instant old = in(panel, view -> {
            Result answer = shared().remembered(request(view, one)).orElseThrow();
            Instant earlier = answer.at().minus(Duration.ofMinutes(17));
            shared().remember(request(view, one), new Result(answer.request(), answer.state(), answer.expectation(), answer.products(), answer.share(), answer.gaps(), answer.inputs(), answer.currency(),
                    answer.done(), answer.total(), answer.message(), earlier));
            return earlier;
        });
        Moment back = follow(panel, one);
        assertEquals(before.stream().map(ProductRow::key).toList(), back.lines().stream().map(ProductRow::key).toList(), "what there was, although it is old");
        String then = java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(old.atZone(shared().clock().getZone()));
        assertEquals(then, back.state());
        assertFalse(back.settled(), "and it is asked for again");
        await("new prices", () -> is(panel, view -> view.settled() && view.shown().at().isAfter(old)));
        assertNotEquals(then, in(panel, view -> view.bar().stateText()));
    }

    @Test void goingThroughTheWatchlistAsksOnlyWhereTheUserStays() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        found(panel);
        List<Instrument> watched = new ArrayList<>();
        for (String id : WATCHED) watched.add(desk.instrument(id));
        // As fast as the arrow keys go; in one turn, so that a busy machine makes no stop of its own on the way.
        in(panel, view -> {
            watched.forEach(view::follow);
            return null;
        });
        found(panel);
        Instrument last = desk.instrument(WATCHED.getLast());
        assertEquals(last.name(), in(panel, view -> view.share().name()));
        for (String id : WATCHED) {
            Request request = in(panel, view -> request(view, desk.instrument(id)));
            boolean asked = desk.context().research().find(com.aresstack.aitrader.application.finder.FittingProducts.class).orElseThrow().known(request).isPresent();
            assertEquals(id.equals(last.id()), asked, id + ": the provider was " + (asked ? "" : "not ") + "asked");
        }
    }
}
