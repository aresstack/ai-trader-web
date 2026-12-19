package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.DisconnectReason;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SessionRecoveryTest {
    private final SessionRecovery recovery = new SessionRecovery(List.of(Duration.ofSeconds(1), Duration.ofSeconds(3)));

    @Test
    void transportFailureIsRetriedWithGrowingDelaysThenNeedsLogin() {
        var first = assertInstanceOf(SessionRecovery.Retry.class, recovery.connectionLost(DisconnectReason.TRANSPORT_ERROR));
        assertEquals(1, first.attempt());
        assertEquals(Duration.ofSeconds(1), first.delay());
        var second = assertInstanceOf(SessionRecovery.Retry.class, recovery.attemptFailed(DisconnectReason.TRANSPORT_ERROR));
        assertEquals(2, second.attempt());
        assertEquals(Duration.ofSeconds(3), second.delay());
        assertInstanceOf(SessionRecovery.LoginRequired.class, recovery.attemptFailed(DisconnectReason.TRANSPORT_ERROR));
    }

    @Test
    void expiredLoginAndServerEndAreNeverResumedAutomatically() {
        var expired = assertInstanceOf(SessionRecovery.LoginRequired.class,
                recovery.connectionLost(DisconnectReason.AUTHENTICATION_EXPIRED));
        assertEquals(DisconnectReason.AUTHENTICATION_EXPIRED, expired.reason());
        assertInstanceOf(SessionRecovery.LoginRequired.class, recovery.connectionLost(DisconnectReason.SERVER_CLOSED));
        assertEquals(0, recovery.attempts());
    }

    @Test
    void attemptThatRevealsExpiredLoginStopsRetrying() {
        assertInstanceOf(SessionRecovery.Retry.class, recovery.connectionLost(DisconnectReason.TRANSPORT_ERROR));
        assertInstanceOf(SessionRecovery.LoginRequired.class, recovery.attemptFailed(DisconnectReason.AUTHENTICATION_EXPIRED));
    }

    @Test
    void deliberateDisconnectIsNotRecovered() {
        assertInstanceOf(SessionRecovery.Stopped.class, recovery.connectionLost(DisconnectReason.USER_REQUESTED));
    }

    @Test
    void successResetsTheAttemptBudget() {
        recovery.connectionLost(DisconnectReason.TRANSPORT_ERROR);
        recovery.attemptFailed(DisconnectReason.TRANSPORT_ERROR);
        recovery.connected();
        var again = assertInstanceOf(SessionRecovery.Retry.class, recovery.connectionLost(DisconnectReason.TRANSPORT_ERROR));
        assertEquals(1, again.attempt());
    }

    @Test
    void unknownCauseIsTreatedAsTransportFailure() {
        assertInstanceOf(SessionRecovery.Retry.class, recovery.connectionLost(DisconnectReason.NONE));
        assertTrue(DisconnectReason.TRANSPORT_ERROR.resumable());
        assertFalse(DisconnectReason.AUTHENTICATION_EXPIRED.resumable());
    }
}
