package io.lakio.farfield.core.preview;

import java.util.Arrays;

/** Tells the sea of a generator with its own terrain from the water it answers (ADR-199, ADR-201). */
public final class GeneratorSea {

    /** No sea: ground lies under the sea level and no fluid covers it. */
    public static final int NONE = Integer.MIN_VALUE;

    private GeneratorSea() {
    }

    /**
     * The first free block above the sea: the surface most places share, the lowest of those shared as
     * often, since a lake of an island may stand higher. {@code said} when no place could show a sea, or
     * when no two agree on its height.
     *
     * @param surfaces the first free block above ground and fluid, at places whose ground is under {@code said}
     * @param said     the sea level the generator says
     */
    public static int level(int[] surfaces, int said) {
        if (surfaces.length == 0) {
            return said;
        }
        int[] sorted = surfaces.clone();
        Arrays.sort(sorted);
        int best = NONE;
        int most = 0;
        int run = 0;
        for (int i = 0; i < sorted.length; i++) {
            run = i > 0 && sorted[i] == sorted[i - 1] ? run + 1 : 1;
            if (sorted[i] >= said && run > most) { // lower, it is dry ground or a pond in a hollow
                most = run;
                best = sorted[i];
            }
        }
        return most == 1 ? said : best;
    }
}
