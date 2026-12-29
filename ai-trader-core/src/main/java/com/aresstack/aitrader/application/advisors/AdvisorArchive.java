package com.aresstack.aitrader.application.advisors;

import java.util.List;

/**
 * Where the conversations with the advisors outlast the program. They are private: an archive keeps them on this
 * computer only.
 */
public interface AdvisorArchive {
    /** Everything kept so far, in any order. What cannot be read any more is left out, never a reason to fail. */
    List<AdvisorMessage> stored();

    /** Keeps one more message. */
    void keep(AdvisorMessage message);
}
