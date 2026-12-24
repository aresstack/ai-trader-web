package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;

import java.time.Clock;

/**
 * The one staff of the running application. The assistant window shows its conversations, and the desk's tools
 * post into them, so an advisor answered from outside the application appears in the same place as the others.
 */
public final class Staff {
    private static final AdvisorDesk DESK = new AdvisorDesk(Advisor.staff(), Clock.systemUTC());

    private Staff() {
    }

    public static AdvisorDesk desk() {
        return DESK;
    }
}
