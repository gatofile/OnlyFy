package app.onlyfy;

public final class CarStartTest {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static void says(CarStart start, String part) { check(start.result().contains(part), "Expected \"" + part + "\", got: " + start.result()); }
    public static void main(String[] args) {
        CarStart start = new CarStart();
        check(!start.connection(false), "The first report is not the end of a drive");
        says(start, "no Android Auto so far");
        check(!start.connection(true), "Connecting is not the end of a drive");
        says(start, "nothing reached OnlyFy's car service");
        start.serviceMade(); says(start, "did not connect to it");
        start.refused(); says(start, "refused");
        start.asked(); says(start, "player was not ready");
        start.playerReady(); says(start, "did not ask for the tabs");
        start.tabs(); says(start, "normally");
        check(start.opened() && !start.result().contains("PROBLEM"), "A normal start looks like a problem");

        // Sleeping: the same process and car service on the next drive.
        check(start.connection(false), "The end of the drive was missed");
        start.left(); start.connection(true);
        check(!start.opened(), "The last drive counted for this one");
        says(start, "did not connect to it");
        start.asked(); start.tabs();
        check(start.opened(), "The second drive did not open");
        start.serviceEnded(); says(start, "nothing reached OnlyFy's car service");

        // Android Auto connects to OnlyFy shortly before it reports the car.
        start = new CarStart();
        start.serviceMade(); start.playerReady(); start.asked(); start.connection(false); start.tabs(); start.connection(true);
        check(start.opened(), "The first \"not connected\" report undid the start");

        check(CarStart.late(300, 0).isEmpty(), "A normal check looks late");
        check(CarStart.late(35_000, 0).contains("35 s late") && !CarStart.late(35_000, 0).contains("slept"), "A held check looks normal");
        check(CarStart.late(35_000, 30_000).contains("slept 30 s"), "The phone's sleep is missing");
        System.out.println("PASS: the log says how far Android Auto got");
    }
}
