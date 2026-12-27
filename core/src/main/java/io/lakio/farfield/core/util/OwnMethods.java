package io.lakio.farfield.core.util;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.Predicate;

/**
 * Finds a method that is not public by the shape of its signature, which
 * holds under every mapping of the game's names.
 */
public final class OwnMethods {

    /**
     * Mixin leaves one of its annotations, kept at run time, on every method
     * it adds to a class: an accessor's or an invoker's own, or its mark of a
     * merged method. Read by name, since core does not depend on Mixin.
     */
    private static final String MIXIN_ANNOTATIONS = "org.spongepowered.asm.mixin.";

    private OwnMethods() {
    }

    /**
     * The one method of {@code methods} with that {@code shape}. When several
     * have it, the one Mixin did not add: another mod's invoker of the method
     * looked for has its shape. Null when none has the shape, or when the
     * shape still tells nothing.
     */
    public static Method only(Method[] methods, Predicate<Method> shape) {
        Method found = null;
        int count = 0;
        Method own = null;
        int ownCount = 0;
        for (Method m : methods) {
            if (!shape.test(m)) {
                continue;
            }
            found = m;
            count++;
            if (!addedByMixin(m)) {
                own = m;
                ownCount++;
            }
        }
        if (count == 1) {
            return found;
        }
        return ownCount == 1 ? own : null;
    }

    /**
     * Whether {@code type}, or a class between it and {@code base}, declares
     * an instance method of that {@code shape}: it overrides {@code base}'s.
     */
    public static boolean overridden(Class<?> type, Class<?> base, Predicate<Method> shape) {
        for (Class<?> c = type; c != null && c != base; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!Modifier.isStatic(m.getModifiers()) && !Modifier.isPrivate(m.getModifiers()) && shape.test(m)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean addedByMixin(Method m) {
        for (Annotation a : m.getDeclaredAnnotations()) {
            if (a.annotationType().getName().startsWith(MIXIN_ANNOTATIONS)) {
                return true;
            }
        }
        return false;
    }
}
