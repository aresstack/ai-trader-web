package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.IdeaMarkets;
import com.aresstack.aitrader.application.ideas.IdeaSource;

import java.util.List;

/** The idea sources that need nothing but daily prices, in the order they are listed to the user. */
public final class ChartIdeas {
    private ChartIdeas() {
    }

    public static List<IdeaSource> sources(IdeaMarkets markets) {
        return List.of(
                new RuleSource("pullback", "Rücksetzer", "Aktien im Aufwärtstrend, die deutlich gefallen sind und gerade wieder nach oben drehen.",
                        List.of(new PullbackRule())),
                new RuleSource("breakout", "Ausbruch", "Aktien, die zum ersten Mal über einem Hoch schließen, an dem sie wochenlang gescheitert sind.",
                        List.of(new BreakoutRule())),
                new SectorSource(), new ChartPicture(markets));
    }
}
