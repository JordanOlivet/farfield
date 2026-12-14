package io.lakio.farfield.core.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModFogQuestionTest {

    /** A render distance of 8 chunks: the far plane the game gives its terrain fog setup. */
    private static final float FAR = 128.0F;

    /** The LOD fog distance the fog is asked at. */
    private static final float ASKED = 4096.0F;

    /** Antarchy's Elythia by day: from 32 blocks to 90 % of the far plane. */
    private static final float DAY_START = 32.0F;
    private static final float DAY_END = FAR * 0.9F;

    /** Asks about a fog, then hears the answer and the fog given again at the far plane. */
    private static boolean asked(ModFogQuestion question, float start, float end, float answerStart, float answerEnd,
                                 float againStart, float againEnd) {
        question.ask(start, end, FAR, ASKED);
        question.answer(answerStart, answerEnd);
        return question.settle(againStart, againEnd);
    }

    @Test
    void theGamesOwnFogIsToldWithoutAsking() {
        // Vanilla's normal branch: from the far plane less a tenth, 4 to 64 blocks, to the far plane.
        assertTrue(ModFogQuestion.isGameOwn(FAR - 12.8F, FAR, FAR));
        assertTrue(ModFogQuestion.isGameOwn(12.0F, 16.0F, 16.0F));
        assertTrue(ModFogQuestion.isGameOwn(960.0F, 1024.0F, 1024.0F));
    }

    @Test
    void aModsFogIsNotTheGamesOwn() {
        assertFalse(ModFogQuestion.isGameOwn(DAY_START, DAY_END, FAR));
        assertFalse(ModFogQuestion.isGameOwn(FAR - 12.8F, FAR * 0.95F, FAR));
        assertFalse(ModFogQuestion.isGameOwn(60.0F, FAR, FAR));
    }

    @Test
    void aModsFogByTheEdgeOrCloserIsAskedAbout() {
        ModFogQuestion question = new ModFogQuestion();
        assertTrue(question.asks(TerrainFogKind.EDGE, DAY_START, DAY_END, FAR, ASKED));
        assertTrue(question.asks(TerrainFogKind.MOD_THICK, 0.0F, FAR * 0.6F, FAR, ASKED));
    }

    @Test
    void theGamesOwnFogIsNotAskedAbout() {
        assertFalse(new ModFogQuestion().asks(TerrainFogKind.EDGE, FAR - 12.8F, FAR, FAR, ASKED));
    }

    @Test
    void thickFogFluidsAndEffectsAreNotAskedAbout() {
        ModFogQuestion question = new ModFogQuestion();
        for (TerrainFogKind kind : new TerrainFogKind[] {TerrainFogKind.THICK, TerrainFogKind.THICK_OPENED,
                TerrainFogKind.FLUID, TerrainFogKind.OTHER}) {
            assertFalse(question.asks(kind, DAY_START, DAY_END, FAR, ASKED), kind.name());
        }
    }

    @Test
    void nothingIsAskedWhereTheFogDistanceIsNoFartherThanTheFarPlane() {
        assertFalse(new ModFogQuestion().asks(TerrainFogKind.EDGE, DAY_START, DAY_END, FAR, FAR));
    }

    @Test
    void aFogThatFollowsTheRenderDistanceComesBackFurther() {
        ModFogQuestion question = new ModFogQuestion();
        assertTrue(asked(question, DAY_START, DAY_END, DAY_START, ASKED * 0.9F, DAY_START, DAY_END));
        assertTrue(question.follows());
        assertFalse(question.givenUp());
        assertEquals(DAY_START, question.answerStart());
        assertEquals(ASKED * 0.9F, question.answerEnd());
    }

    @Test
    void aFogWhoseStartAloneFollowsFollows() {
        ModFogQuestion question = new ModFogQuestion();
        asked(question, 12.8F, 40.0F, 409.6F, 40.0F, 12.8F, 40.0F);
        assertTrue(question.follows());
    }

    @Test
    void aConstantFogComesBackTheSame() {
        ModFogQuestion question = new ModFogQuestion();
        assertTrue(asked(question, 20.0F, 40.0F, 20.0F, 40.0F, 20.0F, 40.0F));
        assertFalse(question.follows());
    }

    @Test
    void theAnswerIsKeptWhileTheValuesThatLedToItDoNotChange() {
        ModFogQuestion question = new ModFogQuestion();
        assertFalse(question.kept(DAY_START, DAY_END, FAR, ASKED));
        asked(question, DAY_START, DAY_END, DAY_START, ASKED * 0.9F, DAY_START, DAY_END);
        assertTrue(question.kept(DAY_START, DAY_END, FAR, ASKED));
        assertFalse(question.kept(31.9F, DAY_END, FAR, ASKED));
        assertFalse(question.kept(DAY_START, 115.0F, FAR, ASKED));
        assertFalse(question.kept(DAY_START, DAY_END, 256.0F, ASKED));
        assertFalse(question.kept(DAY_START, DAY_END, FAR, 8192.0F));
    }

    @Test
    void aFogThatDependsOnTheCallsIsGivenUpForGood() {
        ModFogQuestion question = new ModFogQuestion();
        // Asked again at the far plane, it came back elsewhere: a fog that eases at each call.
        assertFalse(asked(question, DAY_START, DAY_END, DAY_START, ASKED * 0.9F, 33.0F, 118.0F));
        assertTrue(question.givenUp());
        assertFalse(question.kept(DAY_START, DAY_END, FAR, ASKED));
        assertFalse(question.asks(TerrainFogKind.EDGE, DAY_START, DAY_END, FAR, ASKED));
        // A later fog that answers steadily does not bring it back.
        asked(question, 20.0F, 40.0F, 20.0F, 40.0F, 20.0F, 40.0F);
        assertTrue(question.givenUp());
    }

    /** Asks about a fog that moved a little since the last question and comes back the same. */
    private static void constant(ModFogQuestion question, int i) {
        float start = 2.4F + i * 0.001F;
        asked(question, start, 120.0F, start, 120.0F, start, 120.0F);
    }

    @Test
    void aFogThatChangesEveryFrameButAnswersConstantRestsAfterALimit() {
        // Living Horizons: its fog moves a little every frame, and comes back the same at any distance.
        long[] now = {0L};
        ModFogQuestion question = new ModFogQuestion(() -> now[0]);
        for (int i = 0; i < ModFogQuestion.CONSTANT_ANSWERS_LIMIT - 1; i++) {
            constant(question, i);
        }
        assertFalse(question.rested());
        assertTrue(question.asks(TerrainFogKind.EDGE, 3.0F, 120.0F, FAR, ASKED));
        constant(question, 500);
        assertTrue(question.rested());
        assertFalse(question.givenUp());
        assertFalse(question.asks(TerrainFogKind.EDGE, 3.1F, 120.0F, FAR, ASKED));
        now[0] += ModFogQuestion.REST_NANOS;
        assertTrue(question.asks(TerrainFogKind.EDGE, 3.1F, 120.0F, FAR, ASKED));
    }

    @Test
    void aConstantAnswerAfterTheRestRestsAgain() {
        long[] now = {0L};
        ModFogQuestion question = new ModFogQuestion(() -> now[0]);
        for (int i = 0; i < ModFogQuestion.CONSTANT_ANSWERS_LIMIT; i++) {
            constant(question, i);
        }
        now[0] += ModFogQuestion.REST_NANOS;
        constant(question, 500);
        now[0] += ModFogQuestion.REST_NANOS / 2;
        assertFalse(question.asks(TerrainFogKind.EDGE, 3.2F, 120.0F, FAR, ASKED));
    }

    @Test
    void anAnswerThatFollowsEndsTheRest() {
        // Living Horizons in the Overworld, then Antarchy's Elythia: its fog is told again within a second.
        long[] now = {0L};
        ModFogQuestion question = new ModFogQuestion(() -> now[0]);
        for (int i = 0; i < ModFogQuestion.CONSTANT_ANSWERS_LIMIT; i++) {
            constant(question, i);
        }
        now[0] += ModFogQuestion.REST_NANOS;
        asked(question, DAY_START, DAY_END, DAY_START, ASKED * 0.9F, DAY_START, DAY_END);
        assertTrue(question.asks(TerrainFogKind.EDGE, 0.0F, FAR * 0.6F, FAR, ASKED));
    }

    @Test
    void anAnswerThatFollowsStartsTheCountOfConstantAnswersAgain() {
        ModFogQuestion question = new ModFogQuestion();
        for (int round = 0; round < 2; round++) {
            for (int i = 0; i < ModFogQuestion.CONSTANT_ANSWERS_LIMIT - 1; i++) {
                constant(question, i);
            }
            asked(question, DAY_START, DAY_END, DAY_START, ASKED * 0.9F, DAY_START, DAY_END);
        }
        assertFalse(question.rested());
    }

    @Test
    void aFogThatDependsOnTheCallsIsGivenUpWithoutRest() {
        ModFogQuestion question = new ModFogQuestion();
        asked(question, DAY_START, DAY_END, DAY_START, ASKED * 0.9F, 33.0F, 118.0F);
        assertFalse(question.rested());
    }
}
