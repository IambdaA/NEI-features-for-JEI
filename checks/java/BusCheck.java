import java.util.ArrayList;
import java.util.List;
import neiaddon.event.Bus;
import neiaddon.event.Event;
import neiaddon.event.SubscribeEvent;

/**
 * The event bus keeps one broken handler from taking the game down: the exception is caught and reported, the other
 * handlers still run, and a handler that keeps failing is switched off with one report. Plain Java:
 *
 * Run by the build in every tree (shared/gradle/checks.gradle; on its own: ./gradlew neiChecks).
 */
public class BusCheck {

    static int failures;

    static void expect(String what, Object expected, Object actual) {
        if (!expected.equals(actual)) {
            failures++;
            System.out.println("FAIL " + what + ": expected " + expected + " got " + actual);
        } else {
            System.out.println("ok   " + what + " = " + actual);
        }
    }

    public static class Ping extends Event {}

    static int goodRuns;
    static int badRuns;

    public static class Handlers {

        @SubscribeEvent
        static void bad(Ping e) {
            badRuns++;
            throw new IllegalStateException("broken on purpose");
        }

        @SubscribeEvent
        static void good(Ping e) {
            goodRuns++;
        }
    }

    public static void main(String[] args) {
        List<String> reported = new ArrayList<>();
        List<String> disabled = new ArrayList<>();
        Bus.onHandlerError = (name, error) -> reported.add(name);
        Bus.onHandlerDisabled = (name, error) -> disabled.add(name);
        Bus.register(Handlers.class);

        String thrown = null;
        try {
            Bus.post(new Ping());
        } catch (RuntimeException e) {
            thrown = e.toString();
        }
        expect("a failing handler does not throw out of post", "none", thrown == null ? "none" : thrown);
        expect("the other handler still runs", 1, goodRuns);
        expect("the first failure is reported", 1, reported.size());
        expect("report names the handler", true, !reported.isEmpty() && reported.get(0).contains("Handlers.bad"));

        for (int i = 0; i < 20; i++) {
            try {
                Bus.post(new Ping());
            } catch (RuntimeException e) {
                // counted by the expects below
            }
        }
        expect("switched off after " + Bus.MAX_FAILURES + " failures", Bus.MAX_FAILURES, badRuns);
        expect("switched off once", 1, disabled.size());
        expect("only the first failure is reported in full", 1, reported.size());
        expect("the other handler keeps running", 21, goodRuns);

        if (failures > 0) {
            System.out.println(failures + " FAILURE(S)");
            System.exit(1);
        }
        System.out.println("ALL OK");
    }
}
