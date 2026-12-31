package io.lakio.farfield.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.gen.Invoker;

class OwnMethodsTest {

    private static final Predicate<Method> TWO_INTS = m -> m.getReturnType() == void.class
            && m.getParameterCount() == 2 && m.getParameterTypes()[0] == int.class
            && m.getParameterTypes()[1] == int.class;

    @SuppressWarnings("unused")
    private static final class OneOfTheShape {
        void move(int x, int z) {
        }

        void lift(int y) {
        }
    }

    @SuppressWarnings("unused")
    private static final class TwoOfTheShape {
        void move(int x, int z) {
        }

        void resize(int width, int height) {
        }
    }

    @SuppressWarnings("unused")
    private static final class WithAnotherModsAccessors {
        void move(int x, int z) {
        }

        @Invoker
        void othermod$move(int x, int z) {
        }

        @Invoker
        void thirdmod$callMove(int x, int z) {
        }
    }

    @SuppressWarnings("unused")
    private static final class OnlyAnAddedMethod {
        @Invoker
        void othermod$move(int x, int z) {
        }
    }

    @SuppressWarnings("unused")
    private static final class TwoAddedMethods {
        @Invoker
        void othermod$move(int x, int z) {
        }

        @Invoker
        void thirdmod$move(int x, int z) {
        }
    }

    @SuppressWarnings("unused")
    private static final class TwoOfItsOwnOneAnnotated {
        void move(int x, int z) {
        }

        @Deprecated
        void resize(int width, int height) {
        }
    }

    @Test
    void twoMethodsMixinAddedGiveNone() {
        assertNull(OwnMethods.only(TwoAddedMethods.class.getDeclaredMethods(), TWO_INTS));
    }

    @Test
    void anAnnotationThatIsNotMixinsSetsNothingAside() {
        assertNull(OwnMethods.only(TwoOfItsOwnOneAnnotated.class.getDeclaredMethods(), TWO_INTS));
    }

    @Test
    void methodsMixinAddedForOtherModsAreSetAside() {
        Method found = OwnMethods.only(WithAnotherModsAccessors.class.getDeclaredMethods(), TWO_INTS);

        assertEquals("move", found.getName());
    }

    @Test
    void aMethodMixinAddedIsKeptWhenItIsTheOnlyOne() {
        Method found = OwnMethods.only(OnlyAnAddedMethod.class.getDeclaredMethods(), TWO_INTS);

        assertEquals("othermod$move", found.getName());
    }

    @Test
    void theOneMethodOfTheShapeIsFound() {
        Method found = OwnMethods.only(OneOfTheShape.class.getDeclaredMethods(), TWO_INTS);

        assertEquals("move", found.getName());
    }

    @Test
    void noMethodOfTheShapeGivesNone() {
        assertNull(OwnMethods.only(OneOfTheShape.class.getDeclaredMethods(), m -> m.getParameterCount() == 3));
    }

    @Test
    void twoMethodsOfTheShapeGiveNone() {
        assertNull(OwnMethods.only(TwoOfTheShape.class.getDeclaredMethods(), TWO_INTS));
    }

    static class Base {
        protected void update(int a, int b) {
        }
    }

    static class Untouched extends Base {
        static void helper(int a, int b) {
        }

        @SuppressWarnings("UnusedVariable") // its shape is what the test looks for
        private void own(int a, int b) {
        }
    }

    static class Overrides extends Base {
        @Override
        protected void update(int a, int b) {
        }
    }

    static class UnderAnOverride extends Overrides {
    }

    @Test
    void anOverrideIsFoundInTheClassOrUnderTheBase() {
        assertTrue(OwnMethods.overridden(Overrides.class, Base.class, TWO_INTS));
        assertTrue(OwnMethods.overridden(UnderAnOverride.class, Base.class, TWO_INTS));
    }

    @Test
    void theBasesOwnMethodAStaticOrAPrivateOneOverrideNothing() {
        assertFalse(OwnMethods.overridden(Base.class, Base.class, TWO_INTS));
        assertFalse(OwnMethods.overridden(Untouched.class, Base.class, TWO_INTS));
    }
}
