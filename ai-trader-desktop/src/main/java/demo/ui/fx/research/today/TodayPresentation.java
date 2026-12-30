package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import demo.ui.fx.present.Presentable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The cards of the start page and every line on them, for an advisor to name and to frame. */
final class TodayPresentation implements Presentable {
    /** Between the key of a card and that of its line. */
    private static final String OF = "/";

    private final TodayPage page;
    private Runnable release = () -> { };

    TodayPresentation(TodayPage page) {
        this.page = page;
    }

    @Override public String heading() {
        return "Karten der Startseite";
    }

    @Override public List<Item> items() {
        List<Item> items = new ArrayList<>();
        for (CardFrame card : page.frames()) {
            List<String> words = new ArrayList<>();
            for (TodayLine line : lines(card)) words.add(Lead.words(line));
            String rest = words.isEmpty() ? card.shown().content().empty() : String.join("; ", words);
            items.add(new Item(card.key(), card.shown().title() + (rest.isEmpty() ? "" : ": " + rest)));
        }
        return items;
    }

    @Override public List<Item> all() {
        List<Item> items = new ArrayList<>(items());
        for (CardFrame card : page.frames()) for (TodayLine line : lines(card)) items.add(new Item(card.key() + OF + line.key(), Lead.words(line)));
        return items;
    }

    private static List<TodayLine> lines(CardFrame card) {
        TodayContent content = card.shown().content();
        List<TodayLine> lines = new ArrayList<>(content.lines());
        if (content.head() != null) lines.addFirst(content.head());
        return lines;
    }

    @Override public Optional<Spot> show(String id) {
        release();
        for (CardFrame card : page.frames()) {
            if (card.key().equals(id)) {
                card.name(true);
                release = () -> card.name(false);
                page.reveal(card);
                return Optional.of(new Spot(card, card::getLayoutBounds));
            }
            if (!id.startsWith(card.key() + OF)) continue;
            Optional<Lead> place = page.place(card, id.substring(card.key().length() + OF.length()));
            if (place.isEmpty()) continue;
            Lead line = place.get();
            line.name(true);
            release = () -> line.name(false);
            page.reveal(line);
            return Optional.of(new Spot(line, line::getLayoutBounds));
        }
        return Optional.empty();
    }

    @Override public void release() {
        release.run();
        release = () -> { };
    }

    @Override public boolean loading() {
        return page.frames().stream().anyMatch(card -> !card.shown().content().visible());
    }
}
