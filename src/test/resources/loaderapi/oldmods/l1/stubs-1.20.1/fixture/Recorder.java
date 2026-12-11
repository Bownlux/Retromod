package fixture;

public final class Recorder {
    private Recorder() {}

    public static void note(String what) {
        throw new AssertionError("compile-only");
    }
}
