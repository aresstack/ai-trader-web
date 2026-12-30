package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.workspace.PanelKind;

/**
 * The way into the trading school for the rest of the program, as a service in the research services: a window that
 * wants to offer a lesson or explain a term asks here and needs to know nothing else about the school. Every method
 * brings the school's window on screen, or starts the lesson, and may be called from any thread. What the school does
 * not know leads to its start page.
 */
public interface SchoolDesk {
    /** Opens the school where the user left it. */
    void open();

    /** Starts a lesson, e.g. {@code derivate/optionsschein-auswaehlen}. */
    void start(String lessonId);

    /** Opens the glossary at a term. */
    void showTerm(String term);

    /** Opens the instruction with this id. */
    void showHowTo(String howToId);

    /** Opens the help for a kind of window: what it is for, the most frequent things to do in it, a lesson. */
    void showHelp(PanelKind kind);

    /** Opens the exercises on old prices, at this exercise or, with null, at their start page. */
    void showReplay(String exerciseId);
}
