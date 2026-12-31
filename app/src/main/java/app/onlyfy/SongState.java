package app.onlyfy;

/** What Spotify's player says about its songs. It tells a list that ended from a next song that does not start. */
final class SongState {
    private String song = "", heard = "";
    private boolean going, next;

    /** A new page: nothing is known. */
    void clear() { song = heard = ""; going = next = false; }
    /** @param sounding whether music is heard right now; a report can come later than its sound */
    void report(String song, boolean going, boolean next, boolean sounding) { this.song = song; this.going = going; this.next = next; if (sounding) heard = song; }
    /** The song that plays now has begun to sound. */
    void sounds() { heard = song; }
    @Override public String toString() { return "song=" + song + " heard=" + heard + " going=" + going + " next=" + next; }
    /** The player is not paused, and has a song that was not heard yet or one that follows. */
    boolean expectsMusic() { return going && !song.isEmpty() && (next || !song.equals(heard)); }
}
