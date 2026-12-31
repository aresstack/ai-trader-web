package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.MarketScope.Place;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The part of the market a list of news is narrowed to: a place and a line of business, as all windows with a list share
 * them ({@link MarketScope}).
 *
 * @param scope   what was chosen, here or in another window
 * @param members ISINs of the companies in the index the place is; empty for any other place and where nobody knows them
 * @param lines   sector and industry of the company with an ISIN; empty for one nobody has classified
 */
public record MarketPart(MarketScope scope, Set<String> members, Function<String, Optional<Classified>> lines) {
    /** Nothing is narrowed. */
    public static final MarketPart WHOLE = new MarketPart(MarketScope.ALL, Set.of(), isin -> Optional.empty());

    public MarketPart {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(lines, "lines");
        members = Set.copyOf(members);
    }

    public boolean whole() {
        return scope.everything();
    }

    /** Which stories belong to it: those of its companies, and those that are about the place or the line of business itself. */
    Predicate<NewsStory> stories(StoryText said) {
        Branch branch = scope.branch();
        if (branch == null) return this::placed;
        List<SearchWords> called = names(branch);
        return story -> placed(story) && (works(story, branch) || named(called, said.of(story)));
    }

    private boolean placed(NewsStory story) {
        Place place = scope.place();
        if (place == null) return true;
        if (place.isIndex() && story.concerns(place.index(), place.index())) return true;
        if (members.isEmpty()) return place.concerns(story.countries());
        // The news of an index are those of its companies and of its market, not those of every other company there. Where
        // nobody can say which countries it is about, its companies are all there is to go by.
        return story.companies().isEmpty() ? !place.countries().isEmpty() && place.concerns(story.countries())
                : story.companies().stream().anyMatch(members::contains);
    }

    private boolean works(NewsStory story, Branch branch) {
        return story.companies().stream().map(lines).flatMap(Optional::stream).anyMatch(company -> branch.holds(company.sector(), company.industry()));
    }

    private static boolean named(List<SearchWords> names, String said) {
        return names.stream().anyMatch(name -> name.fit(said, Set.of()));
    }

    /** Names a headline would use for it. "Bau und Baustoffe" is none, and one of its words alone means too much else. */
    private static List<SearchWords> names(Branch branch) {
        return Stream.concat(Stream.of(branch.name()), branch.industries().stream()).distinct().filter(name -> !name.contains(" "))
                .map(name -> SearchWords.of(name, text -> Set.of())).toList();
    }
}
