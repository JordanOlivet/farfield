package io.lakio.farfield.core.render;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

/**
 * How many blocks Sodium grows a chunk section by in its render distance
 * test (ADR-189), read from the bytecode of its occlusion culler: each call
 * to the helper that takes a section's nearest point to the camera on one
 * axis passes the section's offset minus the grow, then the offset plus 16
 * plus the grow. The constant of that upper bound is 16 in Sodium 0.5 and
 * 0.6 and in Embeddium 0.3 and 1.0, 17 in Sodium 0.8 and 0.9.
 */
public final class SodiumSectionGrow {

    /** A call whose upper bound did not end with a constant added to the offset. */
    public static final int UNREAD = Integer.MIN_VALUE;

    private static final int SECTION_SIZE = 16;
    private static final String NEAREST = "nearestToZero";
    private static final String NEAREST_DESCRIPTOR = "(II)I";

    private SodiumSectionGrow() {
    }

    /**
     * For each call to the nearest-point helper in a class, the constant
     * added to the offset for its second argument, {@link #UNREAD} when that
     * argument does not end with a constant added.
     *
     * @throws IllegalArgumentException when ASM does not read the class file
     */
    public static int[] upperBounds(byte[] classBytes) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        List<Integer> bounds = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn.getOpcode() == Opcodes.INVOKESTATIC && insn instanceof MethodInsnNode call
                        && call.name.equals(NEAREST) && call.desc.equals(NEAREST_DESCRIPTOR)) {
                    // Read with debug data and frames skipped, the two arguments hold no label or line
                    // node; a jump target among them reads as unread, so the caller falls back.
                    AbstractInsnNode add = call.getPrevious();
                    bounds.add(add != null && add.getOpcode() == Opcodes.IADD ? intConstant(add.getPrevious()) : UNREAD);
                }
            }
        }
        return bounds.stream().mapToInt(Integer::intValue).toArray();
    }

    /**
     * The grow, when every call adds the same constant, of 16 plus a grow
     * smaller than a section; empty when there is no call, a call was not
     * read, the calls disagree, or the constant is not of that form.
     */
    public static OptionalInt fromUpperBounds(int[] upperBoundConstants) {
        if (upperBoundConstants.length == 0) {
            return OptionalInt.empty();
        }
        int constant = upperBoundConstants[0];
        for (int c : upperBoundConstants) {
            if (c != constant) {
                return OptionalInt.empty();
            }
        }
        int grow = constant - SECTION_SIZE;
        return grow >= 0 && grow < SECTION_SIZE ? OptionalInt.of(grow) : OptionalInt.empty();
    }

    private static int intConstant(AbstractInsnNode insn) {
        if (insn == null) {
            return UNREAD;
        }
        int op = insn.getOpcode();
        if (op >= Opcodes.ICONST_M1 && op <= Opcodes.ICONST_5) {
            return op - Opcodes.ICONST_0;
        }
        if ((op == Opcodes.BIPUSH || op == Opcodes.SIPUSH) && insn instanceof IntInsnNode push) {
            return push.operand;
        }
        if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof Integer value) {
            return value;
        }
        return UNREAD;
    }
}
