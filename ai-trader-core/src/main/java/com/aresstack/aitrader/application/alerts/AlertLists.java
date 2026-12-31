package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * The lists of securities an alarm can be set for as a whole: the user's watchlists and what lies in the depot. The desk
 * asks while it holds its own lock, so every answer comes at once, from memory and without another lock.
 */
public interface AlertLists {
    /** One alarm watches no more securities than this: each of them takes a price of its own that keeps coming in. */
    int MOST = 100;

    /** A security on a list and the venue whose price counts there; without one the program chooses it. */
    record Member(Instrument instrument, Listing listing) {
        public Member {
            Objects.requireNonNull(instrument, "instrument");
        }
    }

    /**
     * A list as it is now.
     *
     * @param id      stays the same for ever; it is written into the stored alarms
     * @param members what is on it as far as it is known, in its own order
     * @param holds   whether a security is still on it; also true while nobody can say, e.g. before the login
     * @param nothing what to say while there is nothing on it, e.g. "Depot erst nach der Anmeldung"; without one "Liste ist leer"
     */
    record Listed(String id, String name, List<Member> members, Predicate<Instrument> holds, String nothing) {
        public Listed {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(holds, "holds");
            name = name == null ? "" : name;
            members = List.copyOf(members);
            nothing = nothing == null || nothing.isBlank() ? "Liste ist leer" : nothing;
        }

        /** One that is known completely. */
        public static Listed of(String id, String name, List<Member> members) {
            return new Listed(id, name, members, security -> members.stream().anyMatch(member -> member.instrument().id().equals(security.id())), "");
        }

        /** So many of them count: a security that stands there on two venues is one. */
        public int size() {
            return (int) members.stream().map(member -> member.instrument().id()).distinct().count();
        }
    }

    /** In the order in which they are offered. */
    List<Listed> all();

    default Optional<Listed> find(String id) {
        return all().stream().filter(list -> list.id().equals(id)).findFirst();
    }

    /** Called on any thread, without any lock held, whenever a list has changed, come or gone. */
    Subscription onChange(Runnable changed);

    static AlertLists none() {
        return new AlertLists() {
            @Override public List<Listed> all() {
                return List.of();
            }

            @Override public Subscription onChange(Runnable changed) {
                return () -> { };
            }
        };
    }
}
