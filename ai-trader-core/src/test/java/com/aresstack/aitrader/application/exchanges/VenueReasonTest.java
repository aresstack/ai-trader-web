package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.defaults.SelectionPolicy;
import com.aresstack.aitrader.application.venue.VenueRanking.Basis;
import com.aresstack.aitrader.application.venue.VenueRanking.Choice;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Why a security is shown at one venue and not at another, by the same rules that choose it. */
class VenueReasonTest {
    private static final Instrument SHARE = instrument("Aktie"), OTHER = instrument("Genussschein");
    private static final Listing XETRA = venue("XTR", "Xetra"), FRANKFURT = venue("FRA", "Frankfurt"), TRADEGATE = venue("TDG", "Tradegate"), LOCAL = venue("QTX", "Quotrix");
    private static final List<Listing> ALL = List.of(LOCAL, FRANKFURT, XETRA, TRADEGATE);
    private static final SelectionPolicy RULES = SelectionPolicy.defaults("FRA");

    @Test void theUsersOwnChoiceComesFirst() {
        assertEquals("Du hast diesen Handelsplatz gewählt.", why(RULES.remember(SHARE.id(), "TDG"), SHARE, ALL, TRADEGATE));
        SelectionPolicy preferred = RULES.withPreferredExchange("XTR");
        assertEquals(new VenueReason("Das ist dein bevorzugter Handelsplatz.", true), VenueReason.of(preferred, SHARE, ALL, XETRA));
        assertEquals("An deinem bevorzugten Platz Xetra gibt es ihn nicht. Bei Aktien nimmt das Programm Frankfurt, solange du nichts anderes wählst.",
                why(preferred, SHARE, List.of(LOCAL, FRANKFURT), FRANKFURT));
    }

    @Test void withoutAChoiceTheRulesDecide() {
        assertEquals(new VenueReason("Bei Aktien nimmt das Programm Frankfurt, solange du nichts anderes wählst.", true), VenueReason.of(RULES, SHARE, ALL, FRANKFURT));
        assertEquals("Hier nimmt das Programm Frankfurt, solange du nichts anderes wählst.", why(RULES, OTHER, ALL, FRANKFURT));
        assertEquals("Diesen Platz nennt deine Bank zuerst.", why(RULES, OTHER, List.of(LOCAL, TRADEGATE), LOCAL));
        assertEquals("Der Chart beginnt nach deinen Einstellungen hier, und dieses Fenster folgt ihm.",
                why(RULES.withChartVenuePreselection(true, List.of("XTR")), SHARE, ALL, XETRA));
        Listing issuer = venue("EMI", "Morgan Stanley");
        assertEquals("Hier stellt der Emittent selbst den Kurs.", why(RULES, instrument("Optionsschein"), List.of(LOCAL, issuer), issuer));
    }

    @Test void theComparisonOfTheVenuesSaysWhatDecided() {
        Listing home = new Listing(new ListingId("DEMO.NAS"), "DEMO", "NAS", "Nasdaq", "USD", BigDecimal.ONE);
        List<Listing> all = List.of(FRANKFURT, TRADEGATE, home);
        List<Choice> compared = List.of(new Choice(home, Basis.VOLUME), new Choice(TRADEGATE, Basis.VOLUME));
        assertEquals("Hier wird am meisten gehandelt.", VenueReason.of(RULES, SHARE, all, home, compared).words());
        assertEquals("Von den Plätzen in Euro wird hier am meisten gehandelt.", VenueReason.of(RULES, SHARE, all, TRADEGATE, compared).words());
        assertEquals("Du hast diesen Handelsplatz gewählt.", VenueReason.of(RULES.remember(SHARE.id(), "TDG"), SHARE, all, TRADEGATE, compared).words());
    }

    @Test void otherwiseItCameWithTheSecurity() {
        assertEquals("Nur hier gibt es einen Kurs dafür.", why(RULES, SHARE, List.of(LOCAL), LOCAL));
        assertEquals("Er war für diesen Wert schon eingestellt, zum Beispiel in der Watchlist.", why(RULES, SHARE, ALL, LOCAL));
        assertEquals(why(RULES, SHARE, ALL, LOCAL), why(null, SHARE, ALL, FRANKFURT), "nobody knows the rules");
    }

    private static String why(SelectionPolicy policy, Instrument instrument, List<Listing> venues, Listing shown) {
        return VenueReason.of(policy, instrument, venues, shown).words();
    }

    private static Listing venue(String exchange, String name) {
        return new Listing(new ListingId("DEMO." + exchange), "DEMO", exchange, name, "EUR", BigDecimal.ONE);
    }

    private static Instrument instrument(String type) {
        return new Instrument("DEMO", "Demo AG", "", "EUR", "", "", BigDecimal.ONE, List.of(), "", type, "");
    }
}
