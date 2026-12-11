package io.lakio.farfield.core.shader;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class IrisApiFitTest {

    private static final String UNIFORM_HOLDER = "net/irisshaders/iris/gl/uniform/LocationalUniformHolder.class";
    private static final String TEXTURE_BINDING = "net/irisshaders/iris/gl/sampler/SamplerHolder$TextureBinding.class";

    @Test
    void anIrisWithTheApiFarfieldUsesFits() {
        // Iris 1.11.7, as Farfield compiles against it on 26.3.
        Set<String> classes = Set.of("net/irisshaders/iris/Iris.class", UNIFORM_HOLDER);
        assertNull(IrisApiFit.missing(classes::contains));
    }

    @Test
    void iris112DoesNotFit() {
        // Iris 1.12.3 on 26.3: the uniform holder is gone, the sampler API takes texture bindings.
        Set<String> classes = Set.of("net/irisshaders/iris/Iris.class", TEXTURE_BINDING);
        assertEquals(UNIFORM_HOLDER, IrisApiFit.missing(classes::contains));
    }
}
