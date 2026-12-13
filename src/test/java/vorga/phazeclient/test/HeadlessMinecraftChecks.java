package vorga.phazeclient.test;

import java.lang.reflect.InvocationTargetException;

/** 26.3 ships with official names. Keep Minecraft, Realms and Blaze3D in the same loader. */
public final class HeadlessMinecraftChecks {
    private HeadlessMinecraftChecks() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected a check main class");
        try {
            Class.forName(args[0]).getMethod("main", String[].class).invoke(null, (Object) new String[0]);
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof Exception failure) throw failure;
            if (cause instanceof Error failure) throw failure;
            throw exception;
        }
    }
}
