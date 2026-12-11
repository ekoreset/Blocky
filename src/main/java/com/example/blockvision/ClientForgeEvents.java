package com.example.blockvision;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

@Mod.EventBusSubscriber(modid = BlockVision.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public class ClientForgeEvents {
    /** One highlighted block. */
    private record Hit(BlockPos pos, Block block, float r, float g, float b, double distSq) {}

    /** A group of touching blocks of the same type. Label text is prebuilt so rendering allocates nothing. */
    private record Cluster(Block block, int count, BlockPos nearest, double distSq,
                           double lx, double ly, double lz, float r, float g, float b, int rgb, String label) {}

    /** Cached scan result for one chunk. */
    private static final class ChunkData {
        long[] pos = new long[0];
        Block[] blocks = new Block[0];
        long lastScan;
    }

    private static final int LABEL_LIMIT = 30;
    private static final int PER_CHUNK_CAP = 2000;
    private static final float FILL_ALPHA = 0.22f;

    // ---- results used by the renderer ----
    private static List<Hit> hits = List.of();
    private static List<Cluster> clusters = List.of();

    // ---- scan state ----
    private static final Long2ObjectOpenHashMap<ChunkData> cache = new Long2ObjectOpenHashMap<>();
    private static final Map<Block, float[]> colorCache = new HashMap<>();
    private static final Map<Block, String> nameCache = new HashMap<>();
    private static int cacheKey = 0;
    private static boolean mergeDirty = true;
    private static int sinceMerge = 0;
    private static long tickCounter = 0;
    private static BlockPos lastMergeCenter = null;
    private static int lastPcx = Integer.MIN_VALUE, lastPcz = Integer.MIN_VALUE;
    private static ClientLevel lastLevel = null;
    private static int[][] offsets = new int[0][];
    private static int offsetsRc = -1;

    public static boolean isEnabled() {
        return Config.ENABLED.get();
    }

    public static void setEnabled(boolean value) {
        Config.ENABLED.set(value);
        Config.SPEC.save();
        if (!value) clearAll();
    }

    private static void clearAll() {
        hits = List.of();
        clusters = List.of();
        cache.clear();
        mergeDirty = true;
        lastMergeCenter = null;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();

        while (ClientModEvents.TOGGLE.consumeClick()) {
            setEnabled(!isEnabled());
            if (mc.player != null) {
                mc.player.displayClientMessage(
                        Component.literal("Block Vision: " + (isEnabled() ? "ON" : "OFF")), true);
            }
        }
        while (ClientModEvents.OPEN_MENU.consumeClick()) {
            mc.setScreen(new BlockSelectScreen());
        }

        if (mc.level == null || mc.player == null || !isEnabled()) {
            if (lastLevel != null || !cache.isEmpty()) clearAll();
            lastLevel = null;
            return;
        }
        if (mc.level != lastLevel) { // new world or dimension
            clearAll();
            lastLevel = mc.level;
        }

        Selection.ensureLoaded();
        if (Selection.isEmpty()) {
            if (!cache.isEmpty() || !hits.isEmpty()) clearAll();
            return;
        }
        update(mc.level, mc.player.blockPosition(), mc.player.position());
    }

    // ------------------------------------------------------------------
    // Scanning (time-sliced + cached per chunk)
    // ------------------------------------------------------------------

    private static void ensureOffsets(int rc) {
        if (rc == offsetsRc) return;
        List<int[]> list = new ArrayList<>();
        for (int dx = -rc; dx <= rc; dx++) {
            for (int dz = -rc; dz <= rc; dz++) list.add(new int[]{dx, dz});
        }
        list.sort(Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));
        offsets = list.toArray(new int[0][]);
        offsetsRc = rc;
    }

    private static void update(ClientLevel level, BlockPos center, Vec3 eye) {
        int rc = Config.RADIUS_CHUNKS.get();
        boolean fullHeight = Config.FULL_HEIGHT.get();
        boolean hiddenOnly = Config.HIDDEN_ONLY.get();
        int pcx = center.getX() >> 4, pcz = center.getZ() >> 4, pcy = center.getY() >> 4;

        // Anything that changes what a scan would find invalidates the cache
        int key = Objects.hash(Selection.version(), hiddenOnly, fullHeight, fullHeight ? 0 : rc * 1000 + pcy);
        if (key != cacheKey) {
            cache.clear();
            cacheKey = key;
            mergeDirty = true;
        }
        ensureOffsets(rc);
        tickCounter++;

        // Drop chunks that fell out of range
        if (pcx != lastPcx || pcz != lastPcz || tickCounter % 40 == 0) {
            lastPcx = pcx;
            lastPcz = pcz;
            boolean removed = cache.long2ObjectEntrySet().removeIf(e -> {
                long k = e.getLongKey();
                return Math.abs(ChunkPos.getX(k) - lastPcx) > rc || Math.abs(ChunkPos.getZ(k) - lastPcz) > rc;
            });
            if (removed) mergeDirty = true;
        }

        // Rescan stale chunks, nearest first, within a time budget
        if (tickCounter % Config.SCAN_INTERVAL.get() == 0) {
            long deadline = System.nanoTime() + Config.SCAN_BUDGET_MS.get() * 1_000_000L;
            int cap = Math.min(PER_CHUNK_CAP, Config.MAX_OUTLINES.get());
            BlockPos.MutableBlockPos tmp = new BlockPos.MutableBlockPos();

            for (int[] off : offsets) {
                int cx = pcx + off[0], cz = pcz + off[1];
                long ck = ChunkPos.asLong(cx, cz);
                ChunkData old = cache.get(ck);

                int ring = Math.max(Math.abs(off[0]), Math.abs(off[1]));
                int interval = ring <= 1 ? 2 : ring <= 3 ? 10 : 30;
                if (old != null && tickCounter - old.lastScan < interval) continue;

                ChunkAccess chunk = level.getChunk(cx, cz, ChunkStatus.FULL, false);
                if (chunk == null) {
                    if (old != null) {
                        cache.remove(ck);
                        mergeDirty = true;
                    }
                    continue;
                }

                ChunkData fresh = scanChunk(level, chunk, cx, cz, pcy, rc, fullHeight, hiddenOnly, tmp, cap);
                fresh.lastScan = tickCounter;
                if (old == null || !Arrays.equals(old.pos, fresh.pos) || !Arrays.equals(old.blocks, fresh.blocks)) {
                    mergeDirty = true;
                }
                cache.put(ck, fresh);

                if (System.nanoTime() > deadline) break;
            }
        }

        // Rebuild the sorted hit list / groups only when something changed (or you moved)
        sinceMerge++;
        boolean moved = lastMergeCenter == null || !center.equals(lastMergeCenter);
        if ((mergeDirty && sinceMerge >= 2) || (moved && sinceMerge >= 10)) {
            merge(eye, rc);
            sinceMerge = 0;
            mergeDirty = false;
            lastMergeCenter = center;
        }
    }

    private static ChunkData scanChunk(ClientLevel level, ChunkAccess chunk, int cx, int cz, int pcy, int rc,
                                       boolean fullHeight, boolean hiddenOnly,
                                       BlockPos.MutableBlockPos tmp, int cap) {
        LongArrayList posList = new LongArrayList();
        List<Block> blockList = new ArrayList<>();
        LevelChunkSection[] sections = chunk.getSections();

        outer:
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection sec = sections[i];
            if (sec == null || sec.hasOnlyAir()) continue;
            int secY = level.getSectionYFromSectionIndex(i);
            if (!fullHeight && Math.abs(secY - pcy) > rc) continue;
            // Cheap palette check: skip sections that cannot contain a selected block
            if (!sec.maybeHas(Selection::matches)) continue;
            int baseY = secY << 4;

            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = sec.getBlockState(x, y, z);
                        if (state.isAir() || !Selection.matches(state)) continue;

                        int wx = (cx << 4) + x, wy = baseY + y, wz = (cz << 4) + z;
                        if (hiddenOnly && isExposed(level, wx, wy, wz, tmp)) continue;

                        posList.add(BlockPos.asLong(wx, wy, wz));
                        blockList.add(state.getBlock());
                        if (posList.size() >= cap) break outer;
                    }
                }
            }
        }

        ChunkData d = new ChunkData();
        d.pos = posList.toLongArray();
        d.blocks = blockList.toArray(new Block[0]);
        return d;
    }

    private static boolean isExposed(ClientLevel level, int x, int y, int z, BlockPos.MutableBlockPos m) {
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            m.set(x + d.getStepX(), y + d.getStepY(), z + d.getStepZ());
            if (!level.getBlockState(m).isSolidRender(level, m)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Merge cached chunks -> sorted hits and groups
    // ------------------------------------------------------------------

    private static void merge(Vec3 eye, int rc) {
        int max = Config.MAX_OUTLINES.get();
        int hardCap = max * 5;
        List<Hit> found = new ArrayList<>();

        // nearest chunks first, so the cap never drops the closest blocks
        outer:
        for (int[] off : offsets) {
            ChunkData d = cache.get(ChunkPos.asLong(lastPcx + off[0], lastPcz + off[1]));
            if (d == null) continue;
            for (int i = 0; i < d.pos.length; i++) {
                long p = d.pos[i];
                int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
                Block block = d.blocks[i];
                int rgb = displayColor(block);
                double dx = x + 0.5 - eye.x, dy = y + 0.5 - eye.y, dz = z + 0.5 - eye.z;
                found.add(new Hit(new BlockPos(x, y, z), block,
                        ((rgb >> 16) & 0xFF) / 255f, ((rgb >> 8) & 0xFF) / 255f, (rgb & 0xFF) / 255f,
                        dx * dx + dy * dy + dz * dz));
                if (found.size() >= hardCap) break outer;
            }
        }

        found.sort(Comparator.comparingDouble(Hit::distSq));
        if (found.size() > max) found = new ArrayList<>(found.subList(0, max));

        List<Cluster> cl = buildClusters(found);

        hits = found;
        clusters = cl;
    }

    /** Groups touching blocks (incl. diagonals) of the same type. Input must be sorted nearest-first. */
    private static List<Cluster> buildClusters(List<Hit> found) {
        int n = found.size();
        List<Cluster> out = new ArrayList<>();
        if (n == 0) return out;

        Long2IntOpenHashMap index = new Long2IntOpenHashMap(n * 2);
        index.defaultReturnValue(-1);
        for (int i = 0; i < n; i++) index.put(found.get(i).pos().asLong(), i);

        boolean[] seen = new boolean[n];
        int[] queue = new int[n];

        for (int i = 0; i < n; i++) {
            if (seen[i]) continue;
            Hit start = found.get(i); // nearest member, because the list is sorted
            int head = 0, tail = 0;
            queue[tail++] = i;
            seen[i] = true;
            int count = 0;
            double sx = 0, sz = 0;
            int maxY = start.pos().getY();

            while (head < tail) {
                BlockPos p = found.get(queue[head++]).pos();
                count++;
                sx += p.getX() + 0.5;
                sz += p.getZ() + 0.5;
                if (p.getY() > maxY) maxY = p.getY();

                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            if (dx == 0 && dy == 0 && dz == 0) continue;
                            int j = index.get(BlockPos.asLong(p.getX() + dx, p.getY() + dy, p.getZ() + dz));
                            if (j >= 0 && !seen[j] && found.get(j).block() == start.block()) {
                                seen[j] = true;
                                queue[tail++] = j;
                            }
                        }
                    }
                }
            }

            int rgb = displayColor(start.block());
            String label = count + "x " + blockName(start.block())
                    + " (" + (int) Math.round(Math.sqrt(start.distSq())) + "m)";
            out.add(new Cluster(start.block(), count, start.pos(), start.distSq(),
                    sx / count, maxY + 1.6, sz / count,
                    start.r(), start.g(), start.b(), rgb, label));
        }
        return out;
    }

    private static String blockName(Block b) {
        return nameCache.computeIfAbsent(b, k -> k.getName().getString());
    }

    /** Custom color if set, otherwise the automatic one, as 0xRRGGBB. */
    public static int displayColor(Block block) {
        Integer custom = Selection.getColor(block);
        if (custom != null) return custom & 0xFFFFFF;
        float[] c = defaultColor(block);
        return ((int) (c[0] * 255) << 16) | ((int) (c[1] * 255) << 8) | (int) (c[2] * 255);
    }

    private static float[] defaultColor(Block block) {
        return colorCache.computeIfAbsent(block, b -> {
            ResourceLocation key = ForgeRegistries.BLOCKS.getKey(b);
            String p = key == null ? "" : key.getPath();
            if (p.contains("diamond")) return new float[]{0.2f, 1f, 1f};
            if (p.contains("emerald")) return new float[]{0.1f, 1f, 0.3f};
            if (p.contains("gold")) return new float[]{1f, 0.85f, 0.1f};
            if (p.contains("iron")) return new float[]{0.9f, 0.7f, 0.55f};
            if (p.contains("coal")) return new float[]{0.45f, 0.45f, 0.45f};
            if (p.contains("redstone")) return new float[]{1f, 0.1f, 0.1f};
            if (p.contains("lapis")) return new float[]{0.2f, 0.3f, 1f};
            if (p.contains("copper")) return new float[]{1f, 0.5f, 0.2f};
            if (p.contains("ancient_debris")) return new float[]{0.7f, 0.4f, 0.25f};
            if (p.contains("chest") || p.contains("barrel")) return new float[]{1f, 0.6f, 0.1f};
            if (p.contains("shulker")) return new float[]{0.8f, 0.4f, 1f};
            if (p.contains("quartz")) return new float[]{1f, 1f, 1f};
            int h = (key == null ? 0 : key.toString().hashCode()) * 0x9E3779B1;
            return new float[]{
                    0.4f + ((h & 0xFF) / 255f) * 0.6f,
                    0.4f + (((h >> 8) & 0xFF) / 255f) * 0.6f,
                    0.4f + (((h >> 16) & 0xFF) / 255f) * 0.6f};
        });
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        // AFTER_LEVEL runs once everything else is drawn, on the main framebuffer.
        if (!isEnabled() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        List<Hit> list = hits;
        if (list.isEmpty()) return;
        List<Cluster> groups = clusters;

        Minecraft mc = Minecraft.getInstance();
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        Config.Style style = Config.STYLE.get();
        Vector3f look = camera.getLookVector();
        float lx = look.x(), ly = look.y(), lz = look.z();

        RenderSystem.disableDepthTest();

        // Pass 1: translucent fill
        if (style != Config.Style.OUTLINE) {
            VertexConsumer fill = buffers.getBuffer(ModRenderTypes.THROUGH_WALLS_FILL);
            Matrix4f m = pose.last().pose();
            for (Hit h : list) {
                BlockPos p = h.pos();
                float x = (float) (p.getX() - cam.x), y = (float) (p.getY() - cam.y), z = (float) (p.getZ() - cam.z);
                if ((x + 0.5f) * lx + (y + 0.5f) * ly + (z + 0.5f) * lz < -1.5f) continue; // behind you
                fillBox(fill, m, x - 0.002f, y - 0.002f, z - 0.002f, x + 1.002f, y + 1.002f, z + 1.002f,
                        h.r(), h.g(), h.b(), FILL_ALPHA);
            }
            buffers.endBatch(ModRenderTypes.THROUGH_WALLS_FILL);
        }

        // Pass 2: outlines (every block) and tracers (one per group)
        VertexConsumer lines = buffers.getBuffer(ModRenderTypes.THROUGH_WALLS_LINES);
        Matrix4f m = pose.last().pose();
        Matrix3f n = pose.last().normal();
        if (style != Config.Style.FILLED) {
            for (Hit h : list) {
                BlockPos p = h.pos();
                float x = (float) (p.getX() - cam.x), y = (float) (p.getY() - cam.y), z = (float) (p.getZ() - cam.z);
                if ((x + 0.5f) * lx + (y + 0.5f) * ly + (z + 0.5f) * lz < -1.5f) continue; // behind you
                lineBox(lines, m, n, x - 0.002f, y - 0.002f, z - 0.002f, x + 1.002f, y + 1.002f, z + 1.002f,
                        h.r(), h.g(), h.b(), 1f);
            }
        }
        if (Config.TRACERS.get()) {
            float sx = lx * 0.5f, sy = ly * 0.5f, sz = lz * 0.5f;
            int limit = Math.min(Config.TRACER_COUNT.get(), groups.size());
            for (int i = 0; i < limit; i++) {
                Cluster c = groups.get(i);
                float ex = (float) (c.nearest().getX() + 0.5 - cam.x);
                float ey = (float) (c.nearest().getY() + 0.5 - cam.y);
                float ez = (float) (c.nearest().getZ() + 0.5 - cam.z);
                float dx = ex - sx, dy = ey - sy, dz = ez - sz;
                float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (len < 0.001f) continue;
                dx /= len; dy /= len; dz /= len;
                lines.vertex(m, sx, sy, sz).color(c.r(), c.g(), c.b(), 0.9f).normal(n, dx, dy, dz).endVertex();
                lines.vertex(m, ex, ey, ez).color(c.r(), c.g(), c.b(), 0.9f).normal(n, dx, dy, dz).endVertex();
            }
        }
        buffers.endBatch(ModRenderTypes.THROUGH_WALLS_LINES);

        // Pass 3: floating labels, readable through walls
        if (Config.LABELS.get()) {
            Font font = mc.font;
            int limit = Math.min(LABEL_LIMIT, groups.size());
            for (int i = 0; i < limit; i++) {
                Cluster c = groups.get(i);
                double dx = c.lx() - cam.x, dy = c.ly() - cam.y, dz = c.lz() - cam.z;
                if (dx * lx + dy * ly + dz * lz < 0) continue; // behind you
                double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                float scale = (float) Math.min(0.12, Math.max(0.025, dist * 0.0028));

                pose.pushPose();
                pose.translate(dx, dy, dz);
                pose.mulPose(camera.rotation());
                pose.scale(-scale, -scale, scale);
                font.drawInBatch(c.label(), -font.width(c.label()) / 2f, 0, 0xFF000000 | c.rgb(), false,
                        pose.last().pose(), buffers, Font.DisplayMode.SEE_THROUGH, 0x90000000, 15728880);
                pose.popPose();
            }
            buffers.endBatch();
        }

        RenderSystem.enableDepthTest();
    }

    /** 12 edges of a box, no allocation. */
    private static void lineBox(VertexConsumer vc, Matrix4f m, Matrix3f n,
                                float x1, float y1, float z1, float x2, float y2, float z2,
                                float r, float g, float b, float a) {
        // edges along X
        line(vc, m, n, x1, y1, z1, x2, y1, z1, 1, 0, 0, r, g, b, a);
        line(vc, m, n, x1, y2, z1, x2, y2, z1, 1, 0, 0, r, g, b, a);
        line(vc, m, n, x1, y1, z2, x2, y1, z2, 1, 0, 0, r, g, b, a);
        line(vc, m, n, x1, y2, z2, x2, y2, z2, 1, 0, 0, r, g, b, a);
        // edges along Y
        line(vc, m, n, x1, y1, z1, x1, y2, z1, 0, 1, 0, r, g, b, a);
        line(vc, m, n, x2, y1, z1, x2, y2, z1, 0, 1, 0, r, g, b, a);
        line(vc, m, n, x1, y1, z2, x1, y2, z2, 0, 1, 0, r, g, b, a);
        line(vc, m, n, x2, y1, z2, x2, y2, z2, 0, 1, 0, r, g, b, a);
        // edges along Z
        line(vc, m, n, x1, y1, z1, x1, y1, z2, 0, 0, 1, r, g, b, a);
        line(vc, m, n, x2, y1, z1, x2, y1, z2, 0, 0, 1, r, g, b, a);
        line(vc, m, n, x1, y2, z1, x1, y2, z2, 0, 0, 1, r, g, b, a);
        line(vc, m, n, x2, y2, z1, x2, y2, z2, 0, 0, 1, r, g, b, a);
    }

    private static void line(VertexConsumer vc, Matrix4f m, Matrix3f n,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float nx, float ny, float nz, float r, float g, float b, float a) {
        vc.vertex(m, ax, ay, az).color(r, g, b, a).normal(n, nx, ny, nz).endVertex();
        vc.vertex(m, bx, by, bz).color(r, g, b, a).normal(n, nx, ny, nz).endVertex();
    }

    private static void fillBox(VertexConsumer vc, Matrix4f m,
                                float x1, float y1, float z1, float x2, float y2, float z2,
                                float r, float g, float bl, float a) {
        quad(vc, m, x1, y1, z1, x2, y1, z1, x2, y1, z2, x1, y1, z2, r, g, bl, a); // bottom
        quad(vc, m, x1, y2, z1, x1, y2, z2, x2, y2, z2, x2, y2, z1, r, g, bl, a); // top
        quad(vc, m, x1, y1, z1, x1, y2, z1, x2, y2, z1, x2, y1, z1, r, g, bl, a); // north
        quad(vc, m, x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2, r, g, bl, a); // south
        quad(vc, m, x1, y1, z1, x1, y1, z2, x1, y2, z2, x1, y2, z1, r, g, bl, a); // west
        quad(vc, m, x2, y1, z1, x2, y2, z1, x2, y2, z2, x2, y1, z2, r, g, bl, a); // east
    }

    private static void quad(VertexConsumer vc, Matrix4f m,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             float r, float g, float b, float a) {
        vc.vertex(m, ax, ay, az).color(r, g, b, a).endVertex();
        vc.vertex(m, bx, by, bz).color(r, g, b, a).endVertex();
        vc.vertex(m, cx, cy, cz).color(r, g, b, a).endVertex();
        vc.vertex(m, dx, dy, dz).color(r, g, b, a).endVertex();
    }
}
