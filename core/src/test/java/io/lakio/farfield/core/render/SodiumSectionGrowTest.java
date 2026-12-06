package io.lakio.farfield.core.render;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.util.OptionalInt;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SodiumSectionGrowTest {

    private static final String CULLER = "test/OcclusionCuller";

    /** A class whose one method pushes {@code calls} times the arguments {@code push} writes, then calls {@code name}. */
    private static byte[] culler(String name, int calls, Consumer<MethodVisitor> push) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, CULLER, null, "java/lang/Object", null);
        MethodVisitor method = writer.visitMethod(Opcodes.ACC_STATIC, "isWithinRenderDistance", "(I)V", null, null);
        method.visitCode();
        for (int i = 0; i < calls; i++) {
            push.accept(method);
            method.visitMethodInsn(Opcodes.INVOKESTATIC, CULLER, name, "(II)I", false);
            method.visitInsn(Opcodes.POP);
        }
        method.visitInsn(Opcodes.RETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** {@code nearestToZero(offset - grow, offset + 16 + grow)}, as Sodium's compiler writes it. */
    private static Consumer<MethodVisitor> bounds(int grow) {
        return method -> {
            method.visitVarInsn(Opcodes.ILOAD, 0);
            if (grow != 0) {
                method.visitInsn(Opcodes.ICONST_0 + grow);
                method.visitInsn(Opcodes.ISUB);
            }
            method.visitVarInsn(Opcodes.ILOAD, 0);
            method.visitIntInsn(Opcodes.BIPUSH, 16 + grow);
            method.visitInsn(Opcodes.IADD);
        };
    }

    @Test
    void sodium06AddsSixteenSoItsSectionsAreNotGrown() {
        int[] read = SodiumSectionGrow.upperBounds(culler("nearestToZero", 3, bounds(0)));
        assertArrayEquals(new int[] {16, 16, 16}, read);
        assertEquals(OptionalInt.of(0), SodiumSectionGrow.fromUpperBounds(read));
    }

    @Test
    void sodium08AddsSeventeenSoItsSectionsAreGrownByOneBlock() {
        int[] read = SodiumSectionGrow.upperBounds(culler("nearestToZero", 3, bounds(1)));
        assertArrayEquals(new int[] {17, 17, 17}, read);
        assertEquals(OptionalInt.of(1), SodiumSectionGrow.fromUpperBounds(read));
    }

    @Test
    void aConstantLoadedFromThePoolIsRead() {
        int[] read = SodiumSectionGrow.upperBounds(culler("nearestToZero", 1, method -> {
            method.visitVarInsn(Opcodes.ILOAD, 0);
            method.visitVarInsn(Opcodes.ILOAD, 0);
            method.visitLdcInsn(17);
            method.visitInsn(Opcodes.IADD);
        }));
        assertArrayEquals(new int[] {17}, read);
    }

    @Test
    void anUpperBoundThatAddsNoConstantIsUnread() {
        int[] read = SodiumSectionGrow.upperBounds(culler("nearestToZero", 1, method -> {
            method.visitVarInsn(Opcodes.ILOAD, 0);
            method.visitVarInsn(Opcodes.ILOAD, 0);
            method.visitVarInsn(Opcodes.ILOAD, 0);
            method.visitInsn(Opcodes.IADD);
        }));
        assertArrayEquals(new int[] {SodiumSectionGrow.UNREAD}, read);
        assertEquals(OptionalInt.empty(), SodiumSectionGrow.fromUpperBounds(read));
    }

    @Test
    void callsToAnotherHelperAreNotRead() {
        assertArrayEquals(new int[0], SodiumSectionGrow.upperBounds(culler("clamp", 3, bounds(0))));
    }

    @Test
    void aClassFileVersionAsmDoesNotKnowIsRefused() {
        byte[] future = culler("nearestToZero", 1, bounds(0));
        future[7] = (byte) 0x7f; // major version 127
        assertThrows(IllegalArgumentException.class, () -> SodiumSectionGrow.upperBounds(future));
    }

    @Test
    void noCallReadsAsUnknown() {
        assertEquals(OptionalInt.empty(), SodiumSectionGrow.fromUpperBounds(new int[0]));
    }

    @Test
    void callsThatDisagreeReadAsUnknown() {
        assertEquals(OptionalInt.empty(), SodiumSectionGrow.fromUpperBounds(new int[] {16, 17, 16}));
    }

    @Test
    void aGrowMustBeSmallerThanASection() {
        assertEquals(OptionalInt.of(15), SodiumSectionGrow.fromUpperBounds(new int[] {31}));
        assertEquals(OptionalInt.empty(), SodiumSectionGrow.fromUpperBounds(new int[] {32}));
        assertEquals(OptionalInt.empty(), SodiumSectionGrow.fromUpperBounds(new int[] {15}));
    }
}
