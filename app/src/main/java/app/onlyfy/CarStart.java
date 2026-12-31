package app.onlyfy;

/**
 * How far Android Auto got with opening OnlyFy: car, car service, connection, player, tabs.
 * The log says it in words, because a step that never came leaves no line of its own.
 */
final class CarStart {
    private boolean car, serviceMade, refused, asked, player, tabs;

    void serviceMade() { serviceMade = true; }
    /** Android ended the car service, so nothing that came after it counts any more. */
    void serviceEnded() { serviceMade = player = false; left(); }
    void refused() { refused = true; }
    void asked() { asked = true; }
    void playerReady() { player = true; }
    void tabs() { tabs = true; }

    /** Returns true when the phone has just left the car. The report "not connected" also comes at every start. */
    boolean connection(boolean now) {
        boolean ended = car && !now;
        car = now;
        return ended;
    }
    /** The next drive starts from the beginning, also in the same process. */
    void left() { refused = asked = tabs = false; }

    boolean inCar() { return car; }
    boolean opened() { return asked && player && tabs; }

    String result() {
        if (opened()) return "Android Auto opened OnlyFy normally";
        if (asked && !player) return "PROBLEM: Android Auto connected to OnlyFy, but OnlyFy's player was not ready";
        if (asked) return "PROBLEM: Android Auto connected to OnlyFy, but did not ask for the tabs";
        if (refused) return "PROBLEM: OnlyFy refused the app that asked for its car service";
        if (serviceMade) return (car ? "PROBLEM: " : "") + "the car service runs, but Android Auto did not connect to it";
        return car ? "PROBLEM: Android Auto runs, but nothing reached OnlyFy's car service: it did not try, or the phone blocked it"
            : "no Android Auto so far, and nothing reached OnlyFy's car service";
    }

    /** A check that comes late shows that the phone held OnlyFy back. */
    static String late(long lateMs, long asleepMs) {
        if (lateMs < 2_000L) return "";
        return " (this check came " + lateMs / 1000 + " s late: the phone held OnlyFy back or OnlyFy was busy" +
            (asleepMs >= 1_000L ? "; the phone itself slept " + asleepMs / 1000 + " s" : "") + ")";
    }
}
