package app.onlyfy;

public final class SongStateTest {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    public static void main(String[] args) {
        SongState state = new SongState();
        check(!state.expectsMusic(), "nothing is known yet");
        state.report("one", true, true, false); state.sounds();
        check(state.expectsMusic(), "a song follows");
        state.report("two", true, false, false);
        check(state.expectsMusic(), "the last song was loaded and not heard");
        state.sounds();
        check(!state.expectsMusic(), "the last song was heard: the list has ended");
        state.report("three", true, false, true);
        check(!state.expectsMusic(), "a report after the sound had begun");
        state.report("three", false, true, false);
        check(!state.expectsMusic(), "paused");
        state.report("", false, false, false);
        check(!state.expectsMusic(), "another device plays");
        state.report("four", true, true, false); state.clear();
        check(!state.expectsMusic(), "a new page");
        System.out.println("PASS: a list that ended is told from a next song that does not start.");
    }
}
