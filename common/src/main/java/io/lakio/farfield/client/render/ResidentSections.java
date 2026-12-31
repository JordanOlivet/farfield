package io.lakio.farfield.client.render;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

/**
 * The sections whose mesh is on the GPU, by key and by slot: the slot names
 * a section's record in every per-slot buffer. Render thread; the selection's
 * thread works on copies of the key sets.
 */
final class ResidentSections {

    private static final int SECTION_BYTES = 32;
    /** Ints a slot takes in the GPU culling's buffer ({@code lod_cull.comp}). */
    private static final int CULL_INTS = 16;
    private static final int[] NO_CULL_GROUPS = new int[CULL_INTS];

    private final Long2ObjectOpenHashMap<Resident> sections = new Long2ObjectOpenHashMap<>();
    /** The preview ones, kept with {@link #sections}: what a preview selection takes as ready. */
    private final LongOpenHashSet previewKeys = new LongOpenHashSet();
    /** The real ones and their octants, kept with {@link #sections} for the selection (ADR-147). */
    private final LongOpenHashSet realKeys = new LongOpenHashSet();
    private final Long2IntOpenHashMap realOctants =
            new Long2IntOpenHashMap();
    /**
     * Per slot (ADR-148): the resident section's key and the last time the
     * selection used it (drawn, or relied on to descend), {@link Long#MAX_VALUE}
     * for a free slot. The evictions scan these arrays in order: walking the
     * resident map read every section's object, 1 to 1.5 ms each 60 frames.
     */
    private long[] slotKeys = new long[1024];
    private long[] slotLastUsed = new long[1024];
    private int[] freeSlots = new int[0];
    private int freeSlotCount;
    private int slotCount;
    /** Slots freed since the last selection: reused only after it, so no culled slot draws another section. */
    private final IntArrayList pendingFreeSlots = new IntArrayList();
    /** The sections the last selection relied on to descend (ADR-147): never evicted while it stands. */
    private LongOpenHashSet reliedReal = new LongOpenHashSet();
    private LongOpenHashSet reliedPreview = new LongOpenHashSet();
    private final RememberedSizes remembered;
    /** Per slot, where the section lies and its quads' range. */
    private GlBuffer sectionInfo;
    /** Per slot, its quad groups and flags, for the GPU culling (ADR-146). */
    private GlBuffer cullGroups;
    private final int[] sectionScratch = new int[8];
    private final int[] cullScratch = new int[CULL_INTS];

    ResidentSections(RememberedSizes remembered) {
        this.remembered = remembered;
    }

    /** Makes the per-slot buffers, for {@code slots} slots to start. */
    void create(long slots) {
        sectionInfo = new GlBuffer(Math.max(4096, slots) * SECTION_BYTES);
        cullGroups = new GlBuffer(Math.max(4096, slots) * CULL_INTS * 4);
    }

    /** The buffer of the sections' records, one per slot. */
    int recordsBufferId() {
        return sectionInfo.id();
    }

    /** The buffer of the sections' quad groups, one record per slot. */
    int groupsBufferId() {
        return cullGroups.id();
    }

    Resident get(long key) {
        return sections.get(key);
    }

    boolean containsKey(long key) {
        return sections.containsKey(key);
    }

    int size() {
        return sections.size();
    }

    LongSet keySet() {
        return sections.keySet();
    }

    ObjectCollection<Resident> values() {
        return sections.values();
    }

    /** Every section with its key; the entry is reused from one step to the next. */
    ObjectIterator<Long2ObjectMap.Entry<Resident>> entries() {
        return sections.long2ObjectEntrySet().fastIterator();
    }

    LongOpenHashSet previewKeys() {
        return previewKeys;
    }

    LongOpenHashSet realKeys() {
        return realKeys;
    }

    Long2IntOpenHashMap realOctants() {
        return realOctants;
    }

    /** A section's first mesh arrived: a slot of its own. */
    Resident add(long key) {
        Resident r = new Resident(allocateSlot());
        slotKeys[r.slot] = key;
        slotLastUsed[r.slot] = System.nanoTime();
        sections.put(key, r);
        if (PreviewLayer.isPreview(key)) {
            previewKeys.add(key);
        } else {
            realKeys.add(key);
        }
        return r;
    }

    /** Frees a section's slot; the section, null when it was not resident. */
    Resident remove(long key) {
        Resident r = sections.remove(key);
        if (r == null) {
            return null;
        }
        previewKeys.remove(key);
        realKeys.remove(key);
        realOctants.remove(key);
        releaseSlot(r.slot);
        return r;
    }

    void clear() {
        sections.clear();
        previewKeys.clear();
        realKeys.clear();
        realOctants.clear();
        freeSlotCount = 0;
        slotCount = 0;
        pendingFreeSlots.clear();
    }

    /** The octants a real section's new mesh draws in. */
    void setOctants(long key, int octants) {
        realOctants.put(key, octants);
    }

    /** The slots given out so far: below it, {@link #keyAt} and {@link #lastUsed} answer. */
    int slotCount() {
        return slotCount;
    }

    long keyAt(int slot) {
        return slotKeys[slot];
    }

    /** When the selection last used a slot's section, {@link Long#MAX_VALUE} for a free slot. */
    long lastUsed(int slot) {
        return slotLastUsed[slot];
    }

    void used(Resident r, long time) {
        slotLastUsed[r.slot] = time;
    }

    /** What the selection now applied relied on to descend, real and preview: kept while it stands. */
    void relyOn(LongOpenHashSet real, LongOpenHashSet preview) {
        reliedReal = real;
        reliedPreview = preview;
    }

    boolean relied(long key) {
        return PreviewLayer.isPreview(key) ? reliedPreview.contains(key) : reliedReal.contains(key);
    }

    private int allocateSlot() {
        if (freeSlotCount > 0) {
            return freeSlots[--freeSlotCount];
        }
        int slot = slotCount++;
        if (slotCount > slotKeys.length) {
            slotKeys = java.util.Arrays.copyOf(slotKeys, slotKeys.length * 2);
            slotLastUsed = java.util.Arrays.copyOf(slotLastUsed, slotLastUsed.length * 2);
        }
        remembered.slotsUsed(slotCount);
        long needed = (long) slotCount * SECTION_BYTES;
        if (needed > sectionInfo.size()) {
            sectionInfo.grow(sectionInfo.size() * 2, sectionInfo.size());
        }
        if ((long) slotCount * CULL_INTS * 4 > cullGroups.size()) {
            cullGroups.grow(cullGroups.size() * 2, cullGroups.size());
        }
        return slot;
    }

    private void releaseSlot(int slot) {
        slotLastUsed[slot] = Long.MAX_VALUE;
        // Its GPU record emptied, and the slot kept until the next selection (ADR-146): the culled
        // candidates of the last selection may still name it.
        cullGroups.upload((long) slot * CULL_INTS * 4, NO_CULL_GROUPS);
        pendingFreeSlots.add(slot);
    }

    /**
     * The slots freed since the last selection, out of {@code listed}, the
     * new selection's, then back to the free list: no list names them now.
     */
    void recycleSlots(IntArrayList listed) {
        if (pendingFreeSlots.isEmpty()) {
            return;
        }
        IntOpenHashSet freed = new IntOpenHashSet(pendingFreeSlots);
        listed.removeIf(freed::contains);
        freePendingSlots();
    }

    /** The slots freed since the last selection go back to the free list: no candidate names them now. */
    private void freePendingSlots() {
        for (int i = 0, n = pendingFreeSlots.size(); i < n; i++) {
            freeSlot(pendingFreeSlots.getInt(i));
        }
        pendingFreeSlots.clear();
    }

    private void freeSlot(int slot) {
        if (freeSlots.length == freeSlotCount) {
            freeSlots = java.util.Arrays.copyOf(freeSlots, Math.max(64, freeSlotCount * 2));
        }
        freeSlots[freeSlotCount++] = slot;
    }

    /** Writes a section's records: its place, its quads' range and its groups. */
    void write(long key, Resident r) {
        int level = PreviewLayer.drawLevel(key);
        int size = LodSection.SIZE << level;
        // Reused arrays: the upload copies them at once (glNamedBufferSubData).
        int[] info = sectionScratch;
        info[0] = LodKey.x(key) * size;
        info[1] = LodKey.y(key) * size;
        info[2] = LodKey.z(key) * size;
        info[3] = level;
        info[4] = (int) r.start;
        info[5] = r.quadCount;
        info[6] = r.occluders ? 1 : 0;
        info[7] = PreviewLayer.isPreview(key) ? 1 : 0;
        sectionInfo.upload((long) r.slot * SECTION_BYTES, info);
        int[] record = cullScratch;
        java.util.Arrays.fill(record, 0);
        System.arraycopy(r.groups, 0, record, 0, Math.min(Resident.PLANT_GROUP + 2, r.groups.length));
        record[Resident.PLANT_GROUP + 2] = r.cutout ? 1 : 0;
        cullGroups.upload((long) r.slot * CULL_INTS * 4, record);
    }
}
