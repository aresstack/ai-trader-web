package com.aresstack.aitrader.application.advisors;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The conversations with the staff: one per advisor, each going on without an end. With an {@link AdvisorArchive}
 * they outlast the program; without one they are kept for as long as the application runs. The window shows
 * them; whoever answers for an advisor, a model or an assistant outside the application, reads what the user asked
 * and posts the answer here. Safe to use from any thread; listeners are called on the thread that posted.
 */
public final class AdvisorDesk {
    private final List<Advisor> staff;
    private final Clock clock;
    private final List<AdvisorMessage> messages = new ArrayList<>();
    private final List<Consumer<AdvisorMessage>> listeners = new CopyOnWriteArrayList<>();
    private long posted;
    private AdvisorArchive archive;
    private boolean archiveFailed;

    public AdvisorDesk(List<Advisor> staff, Clock clock) {
        if (staff == null || staff.isEmpty()) throw new IllegalArgumentException("Ein Stab braucht Berater.");
        this.staff = List.copyOf(staff);
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    /**
     * Brings back the conversations kept in the archive and keeps every message from now on there. What was said
     * in this run before stands behind what is brought back. Call once, before the window shows the conversations.
     */
    public void keepIn(AdvisorArchive archive) {
        synchronized (messages) {
            List<AdvisorMessage> thisRun = new ArrayList<>(messages);
            List<AdvisorMessage> stored = new ArrayList<>(archive.stored());
            stored.sort(java.util.Comparator.comparingLong(AdvisorMessage::number));
            messages.clear();
            messages.addAll(stored);
            posted = stored.isEmpty() ? 0 : stored.get(stored.size() - 1).number();
            this.archive = archive;
            for (AdvisorMessage message : thisRun) {
                AdvisorMessage again = new AdvisorMessage(++posted, message.advisorId(), message.speaker(),
                        message.text(), message.time());
                messages.add(again);
                keep(again);
            }
        }
    }

    /** A conversation goes on also when it cannot be written down; the first failure is logged, not every one. */
    private void keep(AdvisorMessage message) {
        if (archive == null) return;
        try {
            archive.keep(message);
            archiveFailed = false;
        } catch (RuntimeException failure) {
            if (!archiveFailed) {
                System.getLogger(AdvisorDesk.class.getName()).log(System.Logger.Level.WARNING,
                        "Das Gespräch mit den Beratern kann nicht gespeichert werden.", failure);
            }
            archiveFailed = true;
        }
    }

    public List<Advisor> staff() {
        return staff;
    }

    public Optional<Advisor> advisor(String id) {
        return staff.stream().filter(advisor -> advisor.id().equals(id)).findFirst();
    }

    /** The user writes to an advisor. */
    public AdvisorMessage ask(String advisorId, String text) {
        return post(advisorId, AdvisorMessage.Speaker.USER, text);
    }

    /** An advisor speaks. */
    public AdvisorMessage say(String advisorId, String text) {
        return post(advisorId, AdvisorMessage.Speaker.ADVISOR, text);
    }

    private AdvisorMessage post(String advisorId, AdvisorMessage.Speaker speaker, String text) {
        if (advisor(advisorId).isEmpty()) {
            throw new IllegalArgumentException("Kein Berater heißt „" + advisorId + "“. Es gibt: "
                    + String.join(", ", staff.stream().map(Advisor::id).toList()) + ".");
        }
        AdvisorMessage message;
        synchronized (messages) {
            message = new AdvisorMessage(++posted, advisorId, speaker, text, clock.instant());
            messages.add(message);
            keep(message);
        }
        listeners.forEach(listener -> listener.accept(message));
        return message;
    }

    /** The conversation with one advisor, oldest first. */
    public List<AdvisorMessage> conversation(String advisorId) {
        synchronized (messages) {
            return messages.stream().filter(message -> message.advisorId().equals(advisorId)).toList();
        }
    }

    /**
     * What the user wrote to an advisor after message {@code afterNumber}: for whoever answers from outside, who
     * remembers the number of the last message it has read.
     */
    public List<AdvisorMessage> asked(String advisorId, long afterNumber) {
        synchronized (messages) {
            return messages.stream().filter(message -> message.advisorId().equals(advisorId)
                    && message.speaker() == AdvisorMessage.Speaker.USER && message.number() > afterNumber).toList();
        }
    }

    /** Called for every new message; returns a handle that ends the notifications. */
    public AutoCloseable onMessage(Consumer<AdvisorMessage> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
