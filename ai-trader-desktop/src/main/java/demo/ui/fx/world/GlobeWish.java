package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.IndustryChoice;
import com.aresstack.aitrader.application.world.WorldCountries;

/**
 * What somebody who explains something wants to see on the globe. Whatever is left out stays as it is.
 *
 * @param place    country, part of the world or strait to turn to; null to stay. Everywhere is the whole globe
 * @param click    clicks the place as the user would, so the events are narrowed to it; otherwise it is only marked
 * @param zoom     how near; null leaves that to the place
 * @param map      what the countries are coloured by; null to leave it
 * @param trade    the industry is chosen or taken away; otherwise it stays
 * @param industry null for all industries, when {@code trade}
 * @param event    id of an event to choose, so its countries are coloured and its page stands beside the globe; null to leave it
 * @param about    the window is to be about one share, or about all again; otherwise that stays
 * @param share    the share whose countries are shown with the events that reach it; null for all shares, when {@code about}
 */
record GlobeWish(WorldCountries.Place place, boolean click, Zoom zoom, GlobePane.Mode map, boolean trade, IndustryChoice industry, String event,
                 boolean about, Company share) {
    enum Zoom {
        /** So near that the place fills the globe. */
        NEAR,
        /** The whole globe. */
        WHOLE,
        /** One step nearer, or farther away. */
        IN, OUT
    }

    boolean industries() {
        return map == GlobePane.Mode.INDUSTRIES || industry != null;
    }
}
