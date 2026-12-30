package com.aresstack.aitrader.domain.school;

import java.util.List;
import java.util.Objects;

/**
 * One of the short questions at the first visit. The answers put the courses into the order that suits this user.
 *
 * @param about   whether the whole program knows the answer or only the school
 * @param ask     the question
 * @param choices the answers to choose from
 */
public record PathQuestion(About about, String ask, List<Choice> choices) {
    public enum About {
        /** What the user wants to be able to do first; the school's own question. */
        GOAL("ziel"),
        /** How much the user knows; part of "Mein Handel" and asked only while nobody has said it. */
        EXPERIENCE("erfahrung"),
        /** What the user trades; part of "Mein Handel" as well. */
        PRODUCTS("produkte");

        private final String word;

        About(String word) {
            this.word = word;
        }

        public String word() {
            return word;
        }
    }

    /**
     * @param means   for a question the whole program knows the answer to: the values of "Mein Handel" it stands for
     * @param courses ids of the courses that help with this answer, the most helpful first
     */
    public record Choice(String text, List<String> means, List<String> courses) {
        public Choice {
            Objects.requireNonNull(text, "text");
            means = List.copyOf(means);
            courses = List.copyOf(courses);
        }
    }

    public PathQuestion {
        Objects.requireNonNull(about, "about");
        Objects.requireNonNull(ask, "ask");
        choices = List.copyOf(choices);
        if (choices.size() < 2) throw new IllegalArgumentException("choices braucht mindestens zwei Antworten");
    }
}
