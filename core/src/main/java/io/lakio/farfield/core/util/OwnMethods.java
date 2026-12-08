package io.lakio.farfield.core.util;

import java.lang.reflect.Method;
import java.util.function.Predicate;

/**
 * Finds a method that is not public by the shape of its signature, which
 * holds under every mapping of the game's names.
 */
public final class OwnMethods {

    private OwnMethods() {
    }

    /**
     * The one method of {@code methods} with that {@code shape}; null when
     * none has it, or when several do and the shape tells nothing.
     */
    public static Method only(Method[] methods, Predicate<Method> shape) {
        Method found = null;
        for (Method m : methods) {
            if (shape.test(m)) {
                if (found != null) {
                    return null;
                }
                found = m;
            }
        }
        return found;
    }
}
