package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;

import java.util.Optional;

/** The running program as far as the school shows something in its windows. Everything returns at once, on any thread. */
public interface SchoolStage {
    /** What someone who asks for it can do with the lesson that runs. */
    enum Steer {
        NEXT("weiter"), BACK("zurück"), PAUSE("anhalten"), RESUME("fortsetzen"),
        /** The next help with the task the user is at. */
        HELP("hilfe"),
        END("beenden");

        private final String word;

        Steer(String word) {
            this.word = word;
        }

        public String word() {
            return word;
        }

        public static Optional<Steer> of(String word) {
            for (Steer steer : values()) if (steer.word.equalsIgnoreCase(word.strip()) || steer.name().equalsIgnoreCase(word.strip())) return Optional.of(steer);
            return Optional.empty();
        }
    }

    /** Gives a lesson; one that runs ends first, and everything it has changed is put back. */
    void lesson(Lesson lesson);

    void howTo(HowTo howTo);

    /** Shows where the program shows the term. */
    void term(GlossaryTerm term);

    void steer(Steer how);

    /** What is being shown and where it is, in words; empty while nothing is. */
    Optional<String> running();
}
