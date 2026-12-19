package com.aresstack.aitrader.domain;

/** Whether a provider section could be read, and if not, why; the UI shows this honestly. */
public enum DataAvailability {
    /** The provider showed the section and it was read. */
    AVAILABLE,
    /** The provider offers the section to logged-in customers only and no session was available. */
    LOGIN_REQUIRED,
    /** The provider has no such section for this security. */
    UNAVAILABLE,
    /** Reading failed; see the error text. */
    ERROR
}
