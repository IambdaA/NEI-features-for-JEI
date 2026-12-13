package neiaddon.event;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * The addon's own event bus. Handlers are static methods marked {@link SubscribeEvent}; each loader module listens to
 * its loader's events and posts them here, one priority at a time, so the order against other mods' listeners (JEI's)
 * is the loader's own.
 *
 * <p>
 * A handler that throws doesn't take the game down: the error is reported once, the other handlers still run, and after
 * {@link #MAX_FAILURES} errors that handler is switched off until the game restarts.
 */
public final class Bus {

    private static final class Handler {

        final Method method;
        final String name;
        int failures;
        volatile boolean off;

        Handler(Method method) {
            this.method = method;
            this.name = method.getDeclaringClass().getName() + "." + method.getName();
        }
    }

    /** Errors a handler may throw before it is switched off. */
    public static final int MAX_FAILURES = 5;

    /** Told of a handler's first error (handler name, error). Set by the client setup to log it. */
    public static volatile BiConsumer<String, Throwable> onHandlerError = (name, error) -> {
        System.err.println("[neiaddon] Error in " + name);
        error.printStackTrace();
    };

    /** Told once when a handler is switched off (handler name, its last error). */
    public static volatile BiConsumer<String, Throwable> onHandlerDisabled = (name, error) ->
        System.err.println("[neiaddon] Switched off " + name + " after " + MAX_FAILURES + " errors");

    private static final Map<Class<?>, Map<EventPriority, List<Handler>>> HANDLERS = new HashMap<>();

    private Bus() {}

    /** Registers every {@link SubscribeEvent} method of the class. Done once, before the loader hooks are installed. */
    public static synchronized void register(Class<?> owner) {
        for (Method m : owner.getDeclaredMethods()) {
            SubscribeEvent sub = m.getAnnotation(SubscribeEvent.class);
            if (sub == null) continue;
            if (!Modifier.isStatic(m.getModifiers()) || m.getParameterCount() != 1
                || !Event.class.isAssignableFrom(m.getParameterTypes()[0])) {
                throw new IllegalArgumentException("Not a static one-event-argument method: " + m);
            }
            m.setAccessible(true);
            HANDLERS.computeIfAbsent(m.getParameterTypes()[0], k -> new EnumMap<>(EventPriority.class))
                .computeIfAbsent(sub.priority(), k -> new ArrayList<>())
                .add(new Handler(m));
        }
    }

    public static synchronized boolean hasHandlers(Class<? extends Event> type, EventPriority priority) {
        Map<EventPriority, List<Handler>> byPriority = HANDLERS.get(type);
        return byPriority != null && byPriority.containsKey(priority);
    }

    /** Whether anything listens to this event at any priority. */
    public static boolean hasHandlers(Class<? extends Event> type) {
        for (EventPriority p : EventPriority.values()) if (hasHandlers(type, p)) return true;
        return false;
    }

    /** Runs the handlers of one priority; a canceled event goes no further. */
    public static void post(Event event, EventPriority priority) {
        List<Handler> list;
        synchronized (Bus.class) {
            Map<EventPriority, List<Handler>> byPriority = HANDLERS.get(event.getClass());
            list = byPriority == null ? null : byPriority.get(priority);
        }
        if (list == null) return;
        for (Handler h : list) {
            if (event.isCanceled()) return;
            if (h.off) continue;
            try {
                h.method.invoke(null, event);
            } catch (InvocationTargetException e) {
                failed(h, e.getCause() == null ? e : e.getCause());
            } catch (IllegalAccessException | RuntimeException e) {
                failed(h, e);
            }
        }
    }

    private static void failed(Handler h, Throwable error) {
        // out of memory or stack: the game is in trouble as a whole, so let the error through
        if (error instanceof VirtualMachineError vm) throw vm;
        int n;
        synchronized (h) {
            n = ++h.failures;
            if (n >= MAX_FAILURES) h.off = true;
        }
        try {
            if (n == 1) onHandlerError.accept(h.name, error);
            if (n == MAX_FAILURES) onHandlerDisabled.accept(h.name, error);
        } catch (RuntimeException | LinkageError ignored) {
            // the report itself failed (no logger or chat yet); the handler is still counted and switched off
        }
    }

    /** Runs every handler, highest priority first (for hooks that have no ordering against other mods). */
    public static <E extends Event> E post(E event) {
        for (EventPriority p : EventPriority.values()) post(event, p);
        return event;
    }
}
