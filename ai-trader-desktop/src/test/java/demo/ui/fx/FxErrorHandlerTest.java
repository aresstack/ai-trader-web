package demo.ui.fx;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An error nobody has caught: what the log and the user learn of it. */
class FxErrorHandlerTest {
    private final Notifications notices = new Notifications();
    private final FxErrorHandler errors = new FxErrorHandler(null, notices);
    private final List<String> logged = new ArrayList<>();
    private final Logger logger = Logger.getLogger(FxErrorHandler.class.getName());
    private final Handler listening = new Handler() {
        @Override public void publish(LogRecord record) {
            logged.add(record.getMessage());
        }

        @Override public void flush() {
        }

        @Override public void close() {
        }
    };

    @BeforeEach void listen() {
        logger.addHandler(listening);
    }

    @AfterEach void stop() {
        logger.removeHandler(listening);
    }

    private static RuntimeException thrownHere(String message) {
        return new IllegalStateException(message);
    }

    @Test void theUserGetsOneNoticeThatLeadsToAReport() {
        AtomicInteger opened = new AtomicInteger();
        errors.reportWith(opened::incrementAndGet);
        for (int i = 0; i < 100; i++) errors.handle(thrownHere("again"));
        assertEquals(1, notices.recent().size());
        Notice notice = notices.recent().getFirst();
        assertEquals("Etwas hat nicht geklappt", notice.title());
        assertEquals(Notice.Kind.PROBLEM, notice.kind());
        assertEquals("Bericht", notice.actions().getFirst().label());
        notice.actions().getFirst().run().run();
        assertEquals(1, opened.get());
        // 1, 2, 4, 8, 16, 32 and 64 times: the log says that it goes on and is not filled with it.
        assertEquals(7, logged.size());
        assertTrue(logged.getLast().contains("zum 64. Mal"), logged.getLast());
    }

    @Test void anotherErrorIsToldAgain() {
        errors.handle(thrownHere("one"));
        notices.settle("unexpected-error");
        List<Notice> later = new ArrayList<>();
        notices.listen(later::add);
        errors.handle(new NullPointerException());
        assertEquals(1, later.size());
    }

    @Test void whatABrokerAnsweredStaysOutOfTheLog() {
        errors.handle(new CompletionException(thrownHere("Depot 7000123456 gesperrt")));
        assertFalse(logged.getFirst().contains("7000123456"), logged.getFirst());
        assertTrue(logged.getFirst().contains("java.lang.IllegalStateException"), logged.getFirst());
        assertTrue(logged.getFirst().contains("FxErrorHandlerTest.thrownHere"), logged.getFirst());
        assertFalse(notices.recent().getFirst().text().contains("7000123456"));
    }

    @Test void whatJavaSaysAboutTheProgramIsWrittenDown() {
        errors.handle(new NullPointerException("Cannot invoke \"Quote.last()\" because \"quote\" is null"));
        assertTrue(logged.getFirst().contains("because \"quote\" is null"), logged.getFirst());
    }

    @Test void aMissingPartIsToldWithWhatHelps() {
        errors.handle(new NoClassDefFoundError("demo/Missing"));
        assertTrue(notices.recent().getFirst().text().startsWith("Ein Teil des Programms fehlt."), notices.recent().getFirst().text());
    }
}
