package io.lakio.farfield.client.sodium;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.render.SodiumSectionGrow;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;

/**
 * Reads the grow of Sodium's render distance test from the bytecode of the
 * Sodium the game loaded (ADR-189), so the hand-off follows whatever version
 * is installed. Sodium's test cannot be called instead: Sodium 0.9 writes it
 * inline in its section graph walk.
 */
public final class SodiumDistanceRule {

    /** Sodium 0.6 on, then Sodium 0.5 and Embeddium 0.3, which keep the old package. */
    private static final String[] CULLERS = {
            "net/caffeinemc/mods/sodium/client/render/chunk/occlusion/OcclusionCuller.class",
            "me/jellysquid/mods/sodium/client/render/chunk/occlusion/OcclusionCuller.class",
    };
    private static final String NEAREST = "nearestToZero";
    private static final String NEAREST_DESCRIPTOR = "(II)I";

    private SodiumDistanceRule() {
    }

    /**
     * The blocks Sodium grows a section by in its distance test, or {@code
     * fallback}, with a warning, when its occlusion culler cannot be read.
     */
    public static int sectionGrow(int fallback) {
        ClassLoader loader = SodiumDistanceRule.class.getClassLoader();
        for (String path : CULLERS) {
            byte[] bytes;
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in == null) {
                    continue;
                }
                bytes = in.readAllBytes();
            } catch (IOException e) {
                Farfield.LOG.warn("Sodium's distance test not read, {} failed to load: sections taken as grown by {} block",
                        path, fallback, e);
                return fallback;
            }
            int[] bounds;
            try {
                bounds = upperBounds(bytes);
            } catch (IllegalArgumentException e) {
                // ASM older than the class file version (ASM 9.7 stops at Java 23).
                Farfield.LOG.warn("Sodium's distance test not read, ASM refused {}: sections taken as grown by {} block",
                        path, fallback, e);
                return fallback;
            }
            OptionalInt grow = SodiumSectionGrow.fromUpperBounds(bounds);
            if (grow.isEmpty()) {
                Farfield.LOG.warn("Sodium's distance test not recognized in {} (upper bounds {}): sections taken as grown by {} block",
                        path, Arrays.toString(bounds), fallback);
                return fallback;
            }
            Farfield.LOG.info("Sodium's distance test read from {}: sections grown by {} block ({} calls)",
                    path, grow.getAsInt(), bounds.length);
            return grow.getAsInt();
        }
        Farfield.LOG.warn("Sodium's distance test not found ({}): sections taken as grown by {} block",
                Arrays.toString(CULLERS), fallback);
        return fallback;
    }

    /**
     * For each call to the nearest-point helper, the constant added to the
     * offset for its second argument, {@link SodiumSectionGrow#UNREAD} when
     * that argument does not end with a constant added.
     */
    static int[] upperBounds(byte[] classBytes) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        List<Integer> bounds = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn.getOpcode() == Opcodes.INVOKESTATIC && insn instanceof MethodInsnNode call
                        && call.name.equals(NEAREST) && call.desc.equals(NEAREST_DESCRIPTOR)) {
                    AbstractInsnNode add = previous(call);
                    bounds.add(add != null && add.getOpcode() == Opcodes.IADD
                            ? intConstant(previous(add)) : SodiumSectionGrow.UNREAD);
                }
            }
        }
        return bounds.stream().mapToInt(Integer::intValue).toArray();
    }

    /** The previous instruction, past labels (negative opcodes). */
    private static AbstractInsnNode previous(AbstractInsnNode insn) {
        AbstractInsnNode p = insn.getPrevious();
        while (p != null && p.getOpcode() < 0) {
            p = p.getPrevious();
        }
        return p;
    }

    private static int intConstant(AbstractInsnNode insn) {
        if (insn == null) {
            return SodiumSectionGrow.UNREAD;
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
        return SodiumSectionGrow.UNREAD;
    }
}
