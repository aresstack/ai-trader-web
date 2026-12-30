package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryPage;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The stories of a news window, one row each, in sections. New stories do not move what the user looks at: the row at the
 * top stays where it is unless the list stands at its beginning, and the chosen story stays chosen.
 */
final class StoryList extends ListView<StoryList.Row> {
    /**
     * @param caption the title of the section this row begins; empty for the other rows
     * @param fresh   whether that section came in since the user last looked
     * @param dated   whether the caption tells the day
     */
    record Row(NewsStory story, String caption, boolean fresh, boolean dated) {
    }

    private final StoryRow.Voice voice;
    private final Consumer<Collection<String>> onSeen;
    private Consumer<NewsStory> onChosen = story -> { };
    private boolean arranging;

    /** @param onSeen told the headlines on screen, so that only those are translated */
    StoryList(StoryRow.Voice voice, Consumer<Collection<String>> onSeen) {
        this.voice = voice;
        this.onSeen = onSeen;
        setId("news-list");
        getStyleClass().add("story-list");
        setCellFactory(list -> new Cell());
        getSelectionModel().selectedItemProperty().addListener((observable, before, now) -> {
            if (!arranging && now != null) onChosen.accept(now.story());
        });
    }

    /** Called when the user chooses a story, also with the arrow keys. */
    void setOnChosen(Consumer<NewsStory> handler) {
        onChosen = handler;
    }

    Optional<NewsStory> chosen() {
        return Optional.ofNullable(getSelectionModel().getSelectedItem()).map(Row::story);
    }

    void show(StoryPage page) {
        List<Row> rows = new ArrayList<>();
        for (StoryPage.Section section : page.sections()) {
            boolean first = true;
            for (NewsStory story : section.stories()) {
                rows.add(new Row(story, first ? section.caption() : "", section.fresh(), section.dated()));
                first = false;
            }
        }
        if (rows.equals(getItems())) {
            refresh();
            return;
        }
        NewsStory chosen = chosen().orElse(null);
        int top = firstVisible();
        NewsStory anchor = top >= 0 && top < getItems().size() ? getItems().get(top).story() : null;
        arranging = true;
        try {
            getItems().setAll(rows);
            getSelectionModel().clearSelection();
            if (chosen != null) indexOf(chosen).ifPresent(getSelectionModel()::select);
        } finally {
            arranging = false;
        }
        scrollTo(anchor == null ? 0 : indexOf(anchor).orElse(0));
    }

    /** Chooses a story as if the user had clicked it. */
    void choose(NewsStory story) {
        indexOf(story).ifPresent(index -> {
            getSelectionModel().clearAndSelect(index);
            reveal(index);
        });
    }

    /** Marks a story as the open one without telling anybody, e.g. the first one when the window opens. */
    void mark(NewsStory story) {
        arranging = true;
        try {
            if (story == null) getSelectionModel().clearSelection();
            else indexOf(story).ifPresent(getSelectionModel()::select);
        } finally {
            arranging = false;
        }
    }

    /** Goes to the next story, or back with a negative number; false at either end. */
    boolean step(int by) {
        int from = getSelectionModel().getSelectedIndex();
        int to = from < 0 ? 0 : from + by;
        if (to < 0 || to >= getItems().size()) return false;
        getSelectionModel().clearAndSelect(to);
        reveal(to);
        return true;
    }

    /** The same event under a later look: a report that came in may have given it another id. */
    Optional<Integer> indexOf(NewsStory story) {
        for (int k = 0; k < getItems().size(); k++) if (getItems().get(k).story().id().equals(story.id())) return Optional.of(k);
        for (int k = 0; k < getItems().size(); k++) {
            if (getItems().get(k).story().holds(story.id()) || story.holds(getItems().get(k).story().id())) return Optional.of(k);
        }
        return Optional.empty();
    }

    private void reveal(int index) {
        VirtualFlow<?> flow = flow();
        if (flow == null || flow.getFirstVisibleCell() == null) {
            scrollTo(index);
            return;
        }
        // The chosen row and the one after it stay in sight, so the user sees what comes next.
        if (index <= flow.getFirstVisibleCell().getIndex()) flow.scrollTo(Math.max(0, index - 1));
        else if (index >= flow.getLastVisibleCell().getIndex() - 1) flow.show(Math.min(getItems().size() - 1, index + 1));
    }

    /** The row at the upper edge; -1 while the list stands at its beginning, where new stories may push it down. */
    private int firstVisible() {
        VirtualFlow<?> flow = flow();
        if (flow == null || flow.getFirstVisibleCell() == null || flow.getPosition() <= 0.0001) return -1;
        return flow.getFirstVisibleCell().getIndex();
    }

    private VirtualFlow<?> flow() {
        return lookup(".virtual-flow") instanceof VirtualFlow<?> flow ? flow : null;
    }

    /** The headlines on screen right now are wished for in German; the others were scrolled past or never seen. */
    void tellSeen() {
        Set<String> titles = new LinkedHashSet<>();
        for (Node node : lookupAll(".story-cell")) {
            if (node instanceof ListCell<?> cell && !cell.isEmpty() && cell.isVisible() && cell.getItem() instanceof Row row) titles.add(row.story().lead().title());
        }
        if (!titles.isEmpty()) onSeen.accept(titles);
    }

    /** A story and, where it begins a section, the title of that above it. */
    private final class Entry extends Region {
        private final Label caption = new Label();
        private final StoryRow row = new StoryRow(voice);

        Entry() {
            caption.getStyleClass().add("story-caption");
            getChildren().addAll(caption, row);
        }

        void show(Row item) {
            caption.setVisible(!item.caption().isEmpty());
            caption.setText(item.caption());
            caption.getStyleClass().remove("fresh");
            if (item.fresh()) caption.getStyleClass().add("fresh");
            row.show(item.story(), item.dated());
        }

        private double above() {
            return caption.isVisible() ? Math.ceil(caption.prefHeight(-1)) : 0;
        }

        @Override public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
        }

        @Override protected double computePrefWidth(double height) {
            // Never wider than the list, so it never scrolls sideways.
            return 0;
        }

        @Override protected double computePrefHeight(double width) {
            return above() + row.prefHeight(width);
        }

        @Override protected void layoutChildren() {
            double above = above();
            caption.resizeRelocate(0, 0, getWidth(), above);
            row.resizeRelocate(0, above, getWidth(), Math.max(0, getHeight() - above));
        }
    }

    private final class Cell extends ListCell<Row> {
        private final Entry entry = new Entry();

        Cell() {
            getStyleClass().add("story-cell");
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }

        @Override protected void updateItem(Row item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                return;
            }
            entry.show(item);
            setGraphic(entry);
            onSeen.accept(List.of(item.story().lead().title()));
        }

        @Override protected double computePrefWidth(double height) {
            return 0;
        }

        @Override protected double computePrefHeight(double width) {
            return getGraphic() == null ? super.computePrefHeight(width) : entry.prefHeight(width);
        }

        @Override protected void layoutChildren() {
            super.layoutChildren();
            if (getGraphic() != null) entry.resizeRelocate(0, 0, getWidth(), getHeight());
        }
    }
}
