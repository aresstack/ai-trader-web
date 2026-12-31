package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayOverview;
import com.aresstack.aitrader.application.today.cards.MarketsCard;
import demo.ui.fx.present.Presentable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The cards of the start page and every line on them, for an advisor to name and to frame. */
final class TodayPresentation implements Presentable {
    /** Between the key of a card and that of its line. */
    private static final String OF = "/";
    /** The head of the page, under the name of the window. */
    private static final String HEAD = "heute";

    private final TodayPage page;
    private final TodayOverview overview;
    private Runnable release = () -> { };

    TodayPresentation(TodayPage page, TodayOverview overview) {
        this.page = page;
        this.overview = overview;
    }

    /** What the user sets in the menu of the window. */
    @Override public List<Choice> choices() {
        List<Choice> choices = new ArrayList<>();
        TodayOverview.Page now = overview.page();
        List<String> shown = now.cards().stream().map(TodayOverview.Shown::title).toList();
        List<String> hidden = now.hidden().stream().map(TodayOverview.Hidden::title).toList();
        choices.add(new Choice("Karte ausblenden", "", shown, title -> now.cards().stream().filter(card -> card.title().equals(title))
                .findFirst().ifPresent(card -> overview.hide(card.key())), "Optionen > Karten"));
        if (!hidden.isEmpty()) choices.add(new Choice("Karte einblenden", "", hidden, title -> now.hidden().stream().filter(card -> card.title().equals(title))
                .findFirst().ifPresent(card -> overview.show(card.key())), "Optionen > Karten"));
        page.selectable(MarketsCard.KEY).ifPresent(card -> {
            market(choices, card, "Markt anzeigen", false);
            market(choices, card, "Markt weglassen", true);
        });
        choices.add(new Choice("Reihenfolge der Karten", now.ownOrder() ? "eigene" : "nach Tageszeit", List.of("nach Tageszeit"), order -> overview.byTimeOfDay(),
                "Optionen > Reihenfolge nach Tageszeit"));
        return choices;
    }

    private static void market(List<Choice> choices, TodayCard.Selectable card, String name, boolean shown) {
        List<TodayCard.Selectable.Option> options = card.options().stream().filter(option -> option.shown() == shown).toList();
        if (options.size() <= (shown ? 1 : 0)) return;
        choices.add(new Choice(name, "", options.stream().map(TodayCard.Selectable.Option::name).toList(), market -> options.stream()
                .filter(option -> option.name().equals(market)).findFirst().ifPresent(option -> {
                    List<String> keys = MarketChoice.shown(card);
                    if (shown) keys.remove(option.key());
                    else keys.add(option.key());
                    card.choose(keys);
                }), "Optionen > Märkte"));
    }

    @Override public String heading() {
        return "Karten der Startseite";
    }

    @Override public List<Item> items() {
        List<Item> items = new ArrayList<>();
        TodayOverview.Page now = overview.page();
        List<String> head = new ArrayList<>();
        head.add(now.header().date());
        now.header().sessions().forEach(session -> head.add(session.text()));
        if (!now.header().market().isEmpty()) head.add(now.header().market());
        items.add(new Item(HEAD, "Heute · " + String.join(" ", head)));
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
        if (id.equals(HEAD)) {
            page.reveal(page.header());
            return Optional.of(new Spot(page.header(), () -> page.header().getLayoutBounds()));
        }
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
        return page.frames().stream().anyMatch(card -> card.shown().loading() && !card.shown().content().visible());
    }
}
