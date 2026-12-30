package vorga.phazeclient.api.system.gfx;

/** Runs every owned release while retaining the first failure and its cleanup failures. */
final class PhazeRelease {
    private PhazeRelease() {}

    static Throwable attempt(Throwable failure, Runnable release) {
        try { release.run(); }
        catch (RuntimeException | Error problem) {
            if (failure == null) return problem;
            if (failure != problem) failure.addSuppressed(problem);
        }
        return failure;
    }

    static void finish(Throwable failure) {
        if (failure instanceof RuntimeException runtime) throw runtime;
        if (failure instanceof Error error) throw error;
    }
}
