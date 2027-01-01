package io.lakio.farfield.server;

import java.lang.reflect.RecordComponent;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * A noise router density read at single blocks for the tiles of a dimension
 * under a ceiling (ADR-204), which hold whole columns of it rather than a
 * surface. Read between two bounds: a tile clamps its values, so one at or
 * past a bound only has to be told as such, and a {@code min} already under
 * the lower bound skips its other side. Equal subtrees are one node that
 * keeps its last value, by column where height does not count: a mod's tree
 * may repeat most of its nodes (627 of 799 in Amplified Nether, whose tile
 * went from 6.0 to 1.9 s).
 *
 * <p>The game's own node types are read by their registered names and the
 * order of their records' parts; any other node is a leaf, computed as it is.
 * A tree of an unexpected shape throws when it is read: {@link CaveTerrain}
 * compares the two readings and falls back on {@link ColumnDensity}. Not
 * thread-safe: one per thread.
 */
final class FastDensity {

    private static final double INF = Double.POSITIVE_INFINITY;

    /** A function of the tree: {@link #eval} is exact strictly between lo and hi, else at or past the bound the value is. */
    private abstract static class Node {
        double min = -INF;
        double max = INF;
        int cost = 1;
        int uses;
        boolean flat;

        abstract double eval(DensityFunction.SinglePointContext at, double lo, double hi);
    }

    private final Map<DensityFunction, Node> nodes = new HashMap<>();
    private final Map<DensityFunction, Node> known = new IdentityHashMap<>();
    private final Node root;

    FastDensity(RandomState state, DensityFunction f) {
        root = node(ColumnDensity.vanilla(f));
    }

    /** The density at a block, exact between {@code -most} and {@code most}, else past the bound it is past. */
    double at(int x, int y, int z, double most) {
        return root.eval(new DensityFunction.SinglePointContext(x, y, z), -most, most);
    }

    private Node node(DensityFunction raw) {
        Node n = known.get(raw);
        if (n == null) {
            DensityFunction f = unwrap(raw);
            n = nodes.get(f);
            if (n == null) {
                n = new Memo(make(f));
                nodes.put(f, n);
            }
            known.put(raw, n);
        }
        n.uses++;
        return n;
    }

    private static DensityFunction unwrap(DensityFunction f) {
        while (f.getClass().isRecord() && f.getClass().getRecordComponents().length == 1
                && parts(f)[0] instanceof Holder<?> h && h.value() instanceof DensityFunction inner) {
            f = inner;
        }
        return f;
    }

    private static Object[] parts(Object record) {
        RecordComponent[] c = record.getClass().getRecordComponents();
        Object[] out = new Object[c.length];
        try {
            for (int i = 0; i < c.length; i++) {
                c[i].getAccessor().setAccessible(true);
                out[i] = c[i].getAccessor().invoke(record);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return out;
    }

    private static String type(DensityFunction f) {
        ResourceLocation key = BuiltInRegistries.DENSITY_FUNCTION_TYPE.getKey(f.codec().codec());
        return key == null ? "?" : key.toString();
    }

    private Node make(DensityFunction f) {
        String type = type(f);
        Node n = switch (type) {
            case "minecraft:interpolated", "minecraft:cache_once", "minecraft:cache_all_in_cell",
                    "minecraft:blend_density" -> pass(f);
            case "minecraft:flat_cache", "minecraft:cache_2d" -> {
                Node in = pass(f);
                in.flat = true;
                yield in;
            }
            case "minecraft:add", "minecraft:mul", "minecraft:min", "minecraft:max" -> two(f, type.substring(10));
            case "minecraft:abs", "minecraft:square", "minecraft:half_negative", "minecraft:quarter_negative",
                    "minecraft:squeeze" -> mapped(f, type.substring(10));
            case "minecraft:clamp" -> clamp(f);
            case "minecraft:range_choice" -> choice(f);
            default -> leaf(f, type);
        };
        n.min = Math.max(n.min, f.minValue());
        n.max = Math.min(n.max, f.maxValue());
        return n;
    }

    private static DensityFunction child(DensityFunction f) {
        for (Object p : parts(f)) {
            if (p instanceof DensityFunction d) {
                return d;
            }
        }
        throw new IllegalStateException("no input in " + f);
    }

    /** A node of its own over its input, so a marker's flatness stays its own. */
    private Node pass(DensityFunction f) {
        Node in = node(child(f));
        Node n = new Node() {
            @Override
            double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
                return in.eval(at, lo, hi);
            }
        };
        n.cost = in.cost;
        n.flat = in.flat;
        return n;
    }

    private Node two(DensityFunction f, String type) {
        Object[] p = parts(f);
        if (!(p[1] instanceof DensityFunction && p[2] instanceof DensityFunction)) { // MulOrAdd: input, min, max, constant
            return scaled(node((DensityFunction) p[1]), type, (double) p[4]);
        }
        DensityFunction fa = unwrap((DensityFunction) p[1]);
        DensityFunction fb = unwrap((DensityFunction) p[2]);
        Node x = node(fa);
        Node y = node(fb);
        Node a = x.cost <= y.cost ? x : y;
        Node b = x.cost <= y.cost ? y : x;
        Node n = switch (type) {
            case "min" -> new Node() {
                @Override
                double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
                    double va = a.eval(at, lo, hi);
                    return va <= lo || va <= b.min ? va : Math.min(va, b.eval(at, lo, Math.min(hi, va)));
                }
            };
            case "max" -> new Node() {
                @Override
                double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
                    double va = a.eval(at, lo, hi);
                    return va >= hi || va >= b.max ? va : Math.max(va, b.eval(at, Math.max(lo, va), hi));
                }
            };
            case "add" -> new Node() {
                @Override
                double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
                    double la = lo - b.max;
                    double ha = hi - b.min;
                    double va = a.eval(at, la, ha);
                    if (va <= la) {
                        return lo;
                    }
                    if (va >= ha) {
                        return hi;
                    }
                    return va + b.eval(at, lo - va, hi - va);
                }
            };
            default -> new Node() {
                @Override
                double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
                    double va = a.eval(at, -INF, INF);
                    if (va == 0) {
                        return 0;
                    }
                    return va * (va > 0 ? b.eval(at, lo / va, hi / va) : b.eval(at, hi / va, lo / va));
                }
            };
        };
        n.cost = a.cost + b.cost;
        n.flat = a.flat && b.flat;
        return n;
    }

    private static Node scaled(Node in, String type, double c) {
        Node n = type.equals("add") ? new Node() {
            @Override
            double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
                return in.eval(at, lo - c, hi - c) + c;
            }
        } : new Node() {
            @Override
            double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
                return c == 0 ? 0 : c * (c > 0 ? in.eval(at, lo / c, hi / c) : in.eval(at, hi / c, lo / c));
            }
        };
        n.cost = in.cost;
        n.flat = in.flat;
        return n;
    }

    private Node mapped(DensityFunction f, String type) {
        Node in = node(child(f));
        Node n = switch (type) {
            case "abs" -> new Node() {
                @Override
                double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
                    return hi <= 0 ? hi : Math.abs(in.eval(at, -hi, hi));
                }
            };
            case "square" -> new Node() {
                @Override
                double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
                    double root = hi <= 0 ? 0 : Math.sqrt(hi) * 1.0001;
                    double v = hi <= 0 ? 0 : in.eval(at, -root, root);
                    return hi <= 0 ? hi : v * v;
                }
            };
            case "squeeze" -> new Node() {
                @Override
                double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
                    double v = Math.max(-1, Math.min(1, in.eval(at, unsqueeze(lo, -1), unsqueeze(hi, 1))));
                    return v / 2 - v * v * v / 24;
                }
            };
            default -> {
                double factor = type.equals("half_negative") ? 0.5 : 0.25;
                yield new Node() {
                    @Override
                    double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
                        double v = in.eval(at, lo < 0 ? lo / factor : lo, hi < 0 ? hi / factor : hi);
                        return v > 0 ? v : v * factor;
                    }
                };
            }
        };
        n.cost = in.cost;
        n.flat = in.flat;
        return n;
    }

    /** An input whose squeezed value is {@code y}, or a little farther on {@code side} (-1 below, 1 above). */
    private static double unsqueeze(double y, int side) {
        if (y * side > 0.45) {
            return side * INF;
        }
        y = y * side < -0.45 ? -0.45 * side : y;
        double x = 2 * y;
        for (int i = 0; i < 4; i++) {
            x = 2 * y + x * x * x / 12;
        }
        return x * side > 0 ? x * 1.02 : x / 1.02;
    }

    private Node clamp(DensityFunction f) {
        Object[] p = parts(f);
        Node in = node((DensityFunction) p[0]);
        double least = (double) p[1];
        double most = (double) p[2];
        Node n = new Node() {
            @Override
            double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
                if (hi <= least || lo >= most) {
                    return hi <= least ? least : most; // at or past the bound whatever the input
                }
                return Math.max(least, Math.min(most, in.eval(at, Math.max(lo, least), Math.min(hi, most))));
            }
        };
        n.cost = in.cost;
        n.flat = in.flat;
        return n;
    }

    private Node choice(DensityFunction f) {
        Object[] p = parts(f);
        Node in = node((DensityFunction) p[0]);
        double from = Math.nextDown((double) p[1]);
        double to = (double) p[2];
        Node inside = node((DensityFunction) p[3]);
        Node outside = node((DensityFunction) p[4]);
        Node n = new Node() {
            @Override
            double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
                double v = in.eval(at, from, to);
                return (v > from && v < to ? inside : outside).eval(at, lo, hi);
            }
        };
        n.cost = in.cost + Math.max(inside.cost, outside.cost);
        n.flat = in.flat && inside.flat && outside.flat;
        return n;
    }

    private Node leaf(DensityFunction f, String type) {
        boolean[] flat = {true};
        int[] count = {0};
        f.mapAll(mapped -> {
            DensityFunction g = unwrap(mapped);
            if (g != mapped) {
                return mapped; // a named reference: its function was seen
            }
            count[0]++;
            flat[0] &= switch (type(g)) {
                case "minecraft:constant", "minecraft:shift_a", "minecraft:shift_b", "minecraft:flat_cache",
                        "minecraft:cache_2d", "minecraft:spline", "minecraft:blend_alpha", "minecraft:blend_offset",
                        "minecraft:add", "minecraft:mul", "minecraft:min", "minecraft:max", "minecraft:abs",
                        "minecraft:square", "minecraft:cube", "minecraft:clamp", "minecraft:squeeze" -> true;
                case "minecraft:noise" -> (double) parts(g)[2] == 0;
                case "minecraft:shifted_noise" -> (double) parts(g)[4] == 0
                        && ((DensityFunction) parts(g)[1]).maxValue() == 0;
                default -> false;
            };
            return g;
        });
        DensityFunction read = ColumnDensity.of(f);
        Node n = new Node() {
            @Override
            double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
                return read.compute(at);
            }
        };
        n.flat = flat[0];
        n.cost = switch (type) {
            case "minecraft:constant", "minecraft:y_clamped_gradient" -> 0;
            case "minecraft:old_blended_noise" -> 30;
            default -> type.startsWith("minecraft:") ? 4 * count[0] : 60 * count[0];
        };
        return n;
    }

    /** The last value told, by column where y does not count. */
    private static final class Memo extends Node {
        private final Node of;
        private int x = Integer.MIN_VALUE;
        private int y;
        private int z;
        private double value;
        private double low;
        private double high;

        Memo(Node of) {
            this.of = of;
            min = of.min;
            max = of.max;
            cost = of.cost;
            flat = of.flat;
        }

        @Override
        double eval(DensityFunction.SinglePointContext at, double lo, double hi) {
            if (cost == 0 || !flat && uses < 2) {
                return of.eval(at, lo, hi);
            }
            if (flat) {
                lo = -INF;
                hi = INF;
            }
            if (x == at.blockX() && z == at.blockZ() && (flat || y == at.blockY())
                    && (value > low && value < high || value <= low && low <= lo || value >= high && high >= hi)) {
                return value;
            }
            double v = of.eval(at, lo, hi);
            x = at.blockX();
            y = at.blockY();
            z = at.blockZ();
            value = v;
            low = lo;
            high = hi;
            return v;
        }
    }
}
