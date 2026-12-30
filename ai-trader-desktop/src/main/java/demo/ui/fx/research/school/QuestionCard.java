package demo.ui.fx.research.school;

import com.aresstack.aitrader.domain.school.LessonStep;
import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.stream.IntStream;

/**
 * A question with its answers to click. For a question that has a right answer the card shows it after the click and
 * gives the reason, both for the answer chosen and for the right one. There are no marks, so nothing is red or green.
 */
final class QuestionCard extends VBox {
    private final List<VBox> answers = new ArrayList<>();
    private int chosen = -1;

    /**
     * @param ask    the question; empty when it stands above already
     * @param chosen called once with the index of the answer
     */
    QuestionCard(String ask, List<String> choices, IntConsumer chosen) {
        getStyleClass().add("question-card");
        setMaxWidth(Article.WIDTH);
        if (!ask.isEmpty()) getChildren().add(Article.words(ask, "question"));
        for (int index = 0; index < choices.size(); index++) {
            int answer = index;
            Button button = new Answer();
            button.getStyleClass().add("answer");
            button.setMaxWidth(Double.MAX_VALUE);
            Label text = Article.words(choices.get(index), "answer-text");
            StackPane sign = new StackPane();
            sign.getStyleClass().add("answer-sign");
            HBox line = new HBox(sign, text);
            line.getStyleClass().add("answer-line");
            line.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(text, Priority.ALWAYS);
            // A button does not wrap a graphic by itself; it has to know how wide it may be.
            line.maxWidthProperty().bind(button.widthProperty().subtract(24));
            line.prefWidthProperty().bind(line.maxWidthProperty());
            button.setGraphic(line);
            button.setMinHeight(Region.USE_PREF_SIZE);
            button.setAccessibleText(choices.get(index));
            button.setOnAction(event -> {
                if (this.chosen >= 0) return;
                this.chosen = answer;
                chosen.accept(answer);
            });
            VBox whole = new VBox(button);
            whole.getStyleClass().add("answer-box");
            answers.add(whole);
            getChildren().add(whole);
        }
    }

    /**
     * A question of a lesson with its answers in another order each time, so that nobody learns the place of the right
     * one.
     *
     * @param answered told once whether the answer was right
     */
    static QuestionCard of(LessonStep.Question question, Random order, Consumer<Boolean> answered) {
        return of(question, question.ask(), order, choice -> answered.accept(choice == question.right()));
    }

    /** As {@link #of}, without the question itself, for where it stands already. @param answered told the answer chosen */
    static QuestionCard answers(LessonStep.Question question, Random order, IntConsumer answered) {
        return of(question, "", order, answered);
    }

    private static QuestionCard of(LessonStep.Question question, String ask, Random order, IntConsumer answered) {
        List<Integer> shown = new ArrayList<>(IntStream.range(0, question.choices().size()).boxed().toList());
        Collections.shuffle(shown, order);
        QuestionCard[] card = new QuestionCard[1];
        card[0] = new QuestionCard(ask, shown.stream().map(question.choices()::get).toList(), index -> {
            card[0].explain(shown.indexOf(question.right()), at -> question.because(shown.get(at)));
            answered.accept(shown.get(index));
        });
        return card[0];
    }

    /** Shows the right answer and says why. */
    private void explain(int right, IntFunction<String> because) {
        String reason = because.apply(right);
        for (int index = 0; index < answers.size(); index++) {
            VBox answer = answers.get(index);
            boolean isRight = index == right, isChosen = index == chosen;
            answer.getStyleClass().add(isRight ? "right" : isChosen ? "missed" : "passed");
            answer.getChildren().get(0).setMouseTransparent(true);
            answer.getChildren().get(0).setFocusTraversable(false);
            if (isRight || isChosen) sign(answer).getChildren().setAll(Icons.of(isRight ? Icons.CHECK : Icons.CLOSE, 12));
            // One reason for all answers stands once, at the right one.
            if (isRight) answer.getChildren().add(Article.words(reason, "because"));
            else if (isChosen && !because.apply(index).equals(reason)) answer.getChildren().add(Article.words(because.apply(index), "because"));
        }
    }

    /** Marks the answer that holds now, for a question that can be answered anew. */
    QuestionCard mark(int index) {
        if (index >= 0 && index < answers.size()) {
            answers.get(index).getStyleClass().add("current");
            sign(answers.get(index)).getChildren().setAll(Icons.of(Icons.CHECK, 12));
        }
        return this;
    }

    /** An answer over two lines is higher: a button asks its graphic for the height of one line only, whatever its width. */
    private static final class Answer extends Button {
        @Override public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
        }

        @Override protected double computePrefHeight(double width) {
            double inside = (width < 0 ? getWidth() : width) - snappedLeftInset() - snappedRightInset();
            return inside <= 0 || getGraphic() == null ? super.computePrefHeight(width)
                    : snappedTopInset() + snapSizeY(getGraphic().prefHeight(inside)) + snappedBottomInset();
        }
    }

    private static StackPane sign(VBox answer) {
        return (StackPane) ((HBox) ((Button) answer.getChildren().get(0)).getGraphic()).getChildren().get(0);
    }

    /** The buttons of the answers in the order shown; for tests. */
    List<Button> buttons() {
        return answers.stream().map(answer -> (Button) answer.getChildren().get(0)).toList();
    }
}
