package app.onlyfy;

/** Decides whether an Android Auto session that used OnlyFy is really over. */
final class CarSessionEnd {
    private boolean used, connected, seenConnection;

    /** Android Auto opened OnlyFy, or keeps it ready in the background. */
    void used() { used = true; }

    /** Returns true when the phone has just left the car. */
    boolean connection(boolean now) {
        boolean ended = connected && !now;
        connected = now;
        seenConnection |= now;
        return ended;
    }

    /**
     * Leaving OnlyFy for another app during the drive is not the end: the phone is
     * still connected. Without a connection report (older Android Auto), only a
     * paused app that the car has released is closed, and only for someone who chose that:
     * Android Auto and the Google app also look at OnlyFy for a moment without any drive.
     */
    boolean shouldClose(boolean enabled, boolean chosen, boolean carBound, boolean phoneVisible, boolean playing) {
        if (connected) return false;
        // The app stays ready for the next drive, so nothing of this one may be left.
        boolean wasUsed = used, reported = seenConnection;
        used = seenConnection = false;
        return wasUsed && enabled && !phoneVisible && (reported || chosen && !carBound && !playing);
    }
}
