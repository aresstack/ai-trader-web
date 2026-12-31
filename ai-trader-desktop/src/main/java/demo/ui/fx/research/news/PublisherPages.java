package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.sec.SecFilingText;
import com.aresstack.aitrader.application.context.ArticleReader.Article;
import com.aresstack.aitrader.application.news.story.StoryTexts;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.DesktopContext;

/**
 * The pages of publishers as far as the user has set the program up to read them: a filing at the SEC itself, every other
 * page through the user's own Argos.
 */
final class PublisherPages implements StoryTexts.Pages {
    /** The texts behind the headlines, for every window and for the advisors. */
    static StoryTexts texts(DesktopContext context) {
        ConnectionController connection = context.connection();
        return new StoryTexts(context.articles(), () -> connection != null && connection.state() == ConnectionController.State.CONNECTED, new PublisherPages());
    }

    @Override public String obstacle(String url) {
        MarketIntel intel = MarketIntel.get();
        if (intel.context() == null || intel.providers() == null) return "Dafür ist nichts eingerichtet";
        if (SecFilingText.reads(url)) return intel.assignments().secContact().isBlank() ? "Die SEC verlangt eine Kontaktangabe" : "";
        return intel.providers().argos().isBlank() ? "Argos ist nicht eingerichtet" : "";
    }

    @Override public Article read(String url) {
        MarketIntel intel = MarketIntel.get();
        if (intel.context() == null) throw new IllegalStateException("Kein Artikelleser eingerichtet.");
        return intel.context().article(url);
    }
}
