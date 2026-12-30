package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.IdeaMarkets;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;

import java.util.List;

/** The idea sources that need nothing but daily prices, in the order they are listed to the user. */
public final class ChartIdeas {
    private ChartIdeas() {
    }

    /** @param strategies the program's strategy catalogue */
    public static List<IdeaSource> sources(IdeaMarkets markets, StrategyAnalysis strategies) {
        return List.of(
                new RuleSource("pullback", "Rücksetzer", "Aktien im Aufwärtstrend, die deutlich gefallen sind und gerade wieder nach oben drehen.",
                        List.of(new PullbackRule())),
                new RuleSource("breakout", "Ausbruch", "Aktien, die zum ersten Mal über einem Hoch schließen, an dem sie wochenlang gescheitert sind.",
                        List.of(new BreakoutRule())),
                new RuleSource("pattern", "Chartmuster", "Bestätigte Muster, nach denen es früher messbar besser lief als sonst.", PatternRule.all()),
                new RuleSource("strategy", "Strategien", "Kaufsignale der Strategien im Programm, die früher messbar besser waren als ein beliebiger Kauf.",
                        StrategyRule.all(strategies)),
                new SectorSource(), new ChartPicture(markets));
    }
}
