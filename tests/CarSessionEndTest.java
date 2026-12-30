package app.onlyfy;

public final class CarSessionEndTest {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static CarSessionEnd drive() {
        CarSessionEnd end = new CarSessionEnd();
        check(!end.connection(false), "Starting outside a car is not the end of a session");
        end.used();
        check(!end.connection(true), "Connecting is not the end of a session");
        return end;
    }
    public static void main(String[] args) {
        CarSessionEnd end = drive();
        check(!end.shouldClose(true, true, false, false, false), "Closed while only switching apps in the car");
        check(end.connection(false), "Leaving the car was missed");
        check(end.shouldClose(true, true, true, false, true), "Did not close after leaving the car");
        check(!end.shouldClose(true, true, false, false, false), "Closed twice for one drive");

        end = drive(); end.connection(false);
        check(!end.shouldClose(false, true, false, false, false), "Closed with the setting off");
        end = drive(); end.connection(false);
        check(!end.shouldClose(true, true, false, true, false), "Closed while open on the phone");
        end = drive(); end.connection(false); end.connection(true);
        check(!end.shouldClose(true, true, false, false, false), "Closed after a brief disconnection");

        end = new CarSessionEnd(); end.connection(true); end.connection(false);
        check(!end.shouldClose(true, true, false, false, false), "Closed although the car never used OnlyFy");
        end.used();
        check(!end.shouldClose(true, true, false, false, true), "A drive without OnlyFy counted for later");
        end = drive(); end.connection(false);
        check(end.shouldClose(true, true, false, false, false), "Did not close after the first drive");
        end.used(); end.connection(true); end.connection(false);
        check(end.shouldClose(true, true, false, false, true), "Did not close after the second drive");
        end = new CarSessionEnd(); end.used();
        check(!end.shouldClose(true, true, false, false, true), "Unreported session closed playing music");
        end.used();
        check(!end.shouldClose(true, true, true, false, false), "Unreported session closed while still bound");
        end.used();
        check(end.shouldClose(true, true, false, false, false), "Unreported session did not close");
        end.used();
        check(!end.shouldClose(true, false, false, false, false), "Closed without a drive although nobody chose it");
        end = drive(); end.connection(false);
        check(end.shouldClose(true, false, false, false, false), "Did not close after a drive by default");
        System.out.println("PASS: OnlyFy closes only after leaving the car, once, and only when enabled");
    }
}
