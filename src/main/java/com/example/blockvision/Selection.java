package com.example.blockvision;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;

/** Which blocks the player picked, and their custom colors. Works with any block from any mod. */
public class Selection {
    /** Color choices when you click a swatch. -1 means "automatic". */
    public static final int[] PALETTE = {
            -1, 0x33FFFF, 0x33FF55, 0xFFD91A, 0xFF3333, 0x3366FF, 0xFF8033, 0xFF55FF, 0xAA55FF, 0xFFFFFF
    };

    private static final Set<Block> blocks = new HashSet<>();
    private static final List<TagKey<Block>> tags = new ArrayList<>();
    private static final Map<Block, Integer> colors = new HashMap<>();
    private static volatile boolean dirty = true;
    private static volatile int version = 0;

    /** Changes whenever the selection or colors change, so caches can reset. */
    public static int version() {
        return version;
    }

    public static void markDirty() {
        dirty = true;
    }

    public static void ensureLoaded() {
        if (!dirty) return;
        dirty = false;
        version++;
        blocks.clear();
        tags.clear();
        colors.clear();
        for (String s : Config.TARGETS.get()) {
            try {
                if (s.startsWith("#")) {
                    tags.add(TagKey.create(Registries.BLOCK, new ResourceLocation(s.substring(1))));
                } else {
                    ResourceLocation id = new ResourceLocation(s);
                    if (ForgeRegistries.BLOCKS.containsKey(id)) blocks.add(ForgeRegistries.BLOCKS.getValue(id));
                }
            } catch (Exception ignored) {
                // bad entry; skip
            }
        }
        for (String s : Config.COLORS.get()) {
            try {
                String[] parts = s.split("=");
                ResourceLocation id = new ResourceLocation(parts[0].trim());
                if (ForgeRegistries.BLOCKS.containsKey(id)) {
                    colors.put(ForgeRegistries.BLOCKS.getValue(id),
                            Integer.parseInt(parts[1].trim().replace("#", ""), 16));
                }
            } catch (Exception ignored) {
                // bad entry; skip
            }
        }
    }

    public static boolean matches(BlockState state) {
        if (blocks.contains(state.getBlock())) return true;
        for (TagKey<Block> t : tags) {
            if (state.is(t)) return true;
        }
        return false;
    }

    public static boolean isSelected(Block b) {
        ensureLoaded();
        if (blocks.contains(b)) return true;
        BlockState s = b.defaultBlockState();
        for (TagKey<Block> t : tags) {
            if (s.is(t)) return true;
        }
        return false;
    }

    public static int count() {
        ensureLoaded();
        return blocks.size();
    }

    public static boolean isEmpty() {
        ensureLoaded();
        return blocks.isEmpty() && tags.isEmpty();
    }

    /** Custom color as 0xRRGGBB, or null for automatic. */
    public static Integer getColor(Block b) {
        ensureLoaded();
        return colors.get(b);
    }

    public static void cycleColor(Block b) {
        ensureLoaded();
        Integer cur = colors.get(b);
        int idx = 0;
        if (cur != null) {
            for (int i = 1; i < PALETTE.length; i++) if (PALETTE[i] == cur) idx = i;
        }
        int next = (idx + 1) % PALETTE.length;
        if (next == 0) colors.remove(b);
        else colors.put(b, PALETTE[next]);
        save();
    }

    public static void toggle(Block b) {
        ensureLoaded();
        if (!blocks.remove(b)) blocks.add(b);
        save();
    }

    public static void addAll(Collection<Block> list) {
        ensureLoaded();
        blocks.addAll(list);
        save();
    }

    public static void clear() {
        ensureLoaded();
        blocks.clear();
        tags.clear();
        save();
    }

    private static void save() {
        version++;
        List<String> out = new ArrayList<>();
        for (Block b : blocks) {
            ResourceLocation k = ForgeRegistries.BLOCKS.getKey(b);
            if (k != null) out.add(k.toString());
        }
        out.sort(String::compareTo);
        for (TagKey<Block> t : tags) out.add("#" + t.location());
        Config.TARGETS.set(out);

        List<String> col = new ArrayList<>();
        for (Map.Entry<Block, Integer> e : colors.entrySet()) {
            ResourceLocation k = ForgeRegistries.BLOCKS.getKey(e.getKey());
            if (k != null) col.add(k + "=" + String.format("%06X", e.getValue() & 0xFFFFFF));
        }
        col.sort(String::compareTo);
        Config.COLORS.set(col);
        Config.SPEC.save();
    }
}
