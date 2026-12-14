package io.github.tro123n.blitzer;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Maps' own speed limit sign in navigation: its manager, handed over by the patch as Maps makes it. Its own dump
 * (and its parts') -- the limit Maps has, whether the setting is on, whether the sign is visible -- goes into the log
 * half a minute into each navigation, so a log shows why no sign is there.
 */
public final class Limits {
    private Limits() {}

    private static volatile WeakReference<Object> manager = new WeakReference<>(null);

    /** Maps supplies the value in its current display units. */
    public static void value(int value, Object units) {
        try {
            String u = String.valueOf(units);
            boolean miles = "1".equals(u) || "3".equals(u) || u.contains("MILE");
            BlitzerDe.MAIN.post(() -> SpeedLimit.maps(value, miles));
        } catch (Throwable ignored) {}
    }

    /** Maps updated its speedometer without necessarily changing the limit. */
    public static void live(int value, boolean miles) {
        try {
            BlitzerDe.MAIN.post(() -> {
                if (Gps.navigatingNow()) SpeedLimit.maps(value, miles);
            });
        } catch (Throwable ignored) {}
    }

    /** From the patch: Maps made its speed limit manager. */
    public static void manager(Object m) {
        Hooks.used(Hooks.LIMITS);
        manager = new WeakReference<>(m);
    }

    /** From Steer: navigation started -- the state into the log a little later (the sign has had time to show). */
    static void navigationStarted() {
        BlitzerDe.MAIN.postDelayed(() -> {
            if (Gps.navigatingNow()) BlitzerDe.log("speed limit: " + dump());
        }, 30_000);
    }

    /** A shareable indicator, independent of the contents of Maps' internal fields. */
    static boolean available() { return manager.get() != null; }

    /** Local Android log only. */
    static String dump() {
        Object m = manager.get();
        if (m == null) return "no manager (not made yet in this Maps run)";
        StringBuilder out = new StringBuilder();
        dumpOf(m, out);
        for (Class<?> k = m.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(m);
                    if (v == null) continue;
                    if (v instanceof android.view.View) {
                        android.view.View view = (android.view.View) v;
                        out.append(" | view ").append(f.getName()).append(": ").append(view.getVisibility() == 0 ? "visible" : "hidden")
                                .append(" alpha ").append(view.getAlpha()).append(" shown ").append(view.isShown())
                                .append(' ').append(view.getWidth()).append('x').append(view.getHeight());
                    } else if (!dumpOf(v, out)) {
                        String s = String.valueOf(v);
                        if (s.length() > 400) s = s.substring(0, 400);
                        if (!s.contains("@")) out.append(" | ").append(f.getName()).append(": ").append(s);
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return out.toString().replace('\n', ' ').replaceAll(" {2,}", " ");
    }

    /** [o]'s own dump(String, PrintWriter), if it has one: appended, true. */
    private static boolean dumpOf(Object o, StringBuilder out) {
        for (Method d : o.getClass().getMethods()) {
            Class<?>[] p = d.getParameterTypes();
            if (p.length != 2 || p[0] != String.class || p[1] != PrintWriter.class || d.getReturnType() != void.class) continue;
            try {
                StringWriter w = new StringWriter();
                PrintWriter pw = new PrintWriter(w);
                d.invoke(o, "", pw);
                pw.flush();
                out.append(" | ").append(w);
                return true;
            } catch (Throwable t) {
                return false;
            }
        }
        return false;
    }
}
