package demo.ui.fx.chart.events;

import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.domain.Instrument;

/** The windows a click on a mark opens. */
interface Opening {
    /** The calendar at this date. */
    void calendar(UpcomingEvent date);

    void company(Instrument instrument);

    void analysts(Instrument instrument);

    void article(String storyId);

    void orders();

    /** A page in the user's browser. */
    void page(String address);
}
