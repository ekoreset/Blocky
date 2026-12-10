package com.example.blockvision;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

@Mod.EventBusSubscriber(modid = BlockVision.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public class ClientForgeEvents {
    private record Hit(BlockPos pos, Block block, float r, float g, float b, double distSq) {}
    private record Stat(Block block, int count, double nearest) {}

    private static final int TRACER_LIMIT = 60;
    private static final float FILL_ALPHA = 0.22f;

    private static int tickCounter = 0;
    private static List<Hit> hits = List.of();
    private static List<Stat> stats = List.of();
    private static final Map<Block, float[]> colorCache = new HashMap<>();

    public static boolean isEnabled() {
        return Config.ENABLED.get();
    }

    public static void setEnabled(boolean value) {
        Config.ENABLED.set(value);
        Config.SPEC.save();
        if (!value) {
            hits = List.of();
            stats = List.of();
        }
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
            hits = List.of();
            stats = List.of();
            return;
        }
        Selection.ensureLoaded();
        if (tickCounter++ % Config.SCAN_INTERVAL.get() == 0) {
            if (Selection.isEmpty()) {
                hits = List.of();
                stats = List.of();
            } else {
                scan(mc.level, mc.player.blockPosition(), mc.player.position());
            }
        }
    }

    private static void scan(ClientLevel level, BlockPos center, Vec3 eye) {
        int r = Config.RADIUS.get();
        int max = Config.MAX_OUTLINES.get();
        int hardCap = max * 5;
        boolean hiddenOnly = Config.HIDDEN_ONLY.get();
        List<Hit> found = new ArrayList<>();
        BlockPos.MutableBlockPos tmp = new BlockPos.MutableBlockPos();

        int minCX = (center.getX() - r) >> 4, maxCX = (center.getX() + r) >> 4;
        int minCZ = (center.getZ() - r) >> 4, maxCZ = (center.getZ() + r) >> 4;
        int minY = center.getY() - r, maxY = center.getY() + r;

        outer:
        for (int cx = minCX; cx <= maxCX; cx++) {
            for (int cz = minCZ; cz <= maxCZ; cz++) {
                ChunkAccess chunk = level.getChunk(cx, cz, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();

                for (int i = 0; i < sections.length; i++) {
                    LevelChunkSection sec = sections[i];
                    if (sec == null || sec.hasOnlyAir()) continue;
                    int baseY = level.getSectionYFromSectionIndex(i) << 4;
                    if (baseY + 15 < minY || baseY > maxY) continue;
                    if (!sec.maybeHas(Selection::matches)) continue;

                    for (int x = 0; x < 16; x++) {
                        int wx = (cx << 4) + x;
                        if (wx < center.getX() - r || wx > center.getX() + r) continue;
                        for (int z = 0; z < 16; z++) {
                            int wz = (cz << 4) + z;
                            if (wz < center.getZ() - r || wz > center.getZ() + r) continue;
                            for (int y = 0; y < 16; y++) {
                                int wy = baseY + y;
                                if (wy < minY || wy > maxY) continue;
                                BlockState state = sec.getBlockState(x, y, z);
                                if (state.isAir() || !Selection.matches(state)) continue;

                                BlockPos pos = new BlockPos(wx, wy, wz);
                                if (hiddenOnly && isExposed(level, pos, tmp)) continue;

                                Block block = state.getBlock();
                                int rgb = displayColor(block);
                                double dx = wx + 0.5 - eye.x, dy = wy + 0.5 - eye.y, dz = wz + 0.5 - eye.z;
                                found.add(new Hit(pos, block,
                                        ((rgb >> 16) & 0xFF) / 255f,
                                        ((rgb >> 8) & 0xFF) / 255f,
                                        (rgb & 0xFF) / 255f,
                                        dx * dx + dy * dy + dz * dz));
                                if (found.size() >= hardCap) break outer;
                            }
                        }
                    }
                }
            }
        }

        found.sort(Comparator.comparingDouble(Hit::distSq));
        if (found.size() > max) found = new ArrayList<>(found.subList(0, max));

        Map<Block, double[]> agg = new HashMap<>();
        for (Hit h : found) {
            double[] a = agg.computeIfAbsent(h.block(), k -> new double[]{0, h.distSq()});
            a[0]++;
            if (h.distSq() < a[1]) a[1] = h.distSq();
        }
        List<Stat> st = new ArrayList<>();
        for (Map.Entry<Block, double[]> e : agg.entrySet()) {
            st.add(new Stat(e.getKey(), (int) e.getValue()[0], Math.sqrt(e.getValue()[1])));
        }
        st.sort(Comparator.comparingDouble(Stat::nearest));

        hits = found;
        stats = st;
    }

    private static boolean isExposed(ClientLevel level, BlockPos p, BlockPos.MutableBlockPos m) {
        for (Direction d : Direction.values()) {
            m.setWithOffset(p, d);
            BlockState s = level.getBlockState(m);
            if (!s.isSolidRender(level, m)) return true;
        }
        return false;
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

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (!isEnabled() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        List<Hit> list = hits;
        if (list.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        Config.Style style = Config.STYLE.get();

        // Pass 1: translucent fill
        if (style != Config.Style.OUTLINE) {
            VertexConsumer fill = buffers.getBuffer(ModRenderTypes.THROUGH_WALLS_FILL);
            Matrix4f m = pose.last().pose();
            for (Hit h : list) {
                AABB b = new AABB(h.pos()).inflate(0.002).move(-cam.x, -cam.y, -cam.z);
                fillBox(fill, m, b, h.r(), h.g(), h.b(), FILL_ALPHA);
            }
            buffers.endBatch(ModRenderTypes.THROUGH_WALLS_FILL);
        }

        // Pass 2: outlines and tracers
        VertexConsumer lines = buffers.getBuffer(ModRenderTypes.THROUGH_WALLS_LINES);
        if (style != Config.Style.FILLED) {
            for (Hit h : list) {
                AABB b = new AABB(h.pos()).inflate(0.002).move(-cam.x, -cam.y, -cam.z);
                LevelRenderer.renderLineBox(pose, lines, b, h.r(), h.g(), h.b(), 1f);
            }
        }
        if (Config.TRACERS.get()) {
            Matrix4f m = pose.last().pose();
            Matrix3f n = pose.last().normal();
            Vector3f look = event.getCamera().getLookVector();
            float sx = look.x() * 0.6f, sy = look.y() * 0.6f, sz = look.z() * 0.6f;
            int count = Math.min(TRACER_LIMIT, list.size());
            for (int i = 0; i < count; i++) {
                Hit h = list.get(i);
                float ex = (float) (h.pos().getX() + 0.5 - cam.x);
                float ey = (float) (h.pos().getY() + 0.5 - cam.y);
                float ez = (float) (h.pos().getZ() + 0.5 - cam.z);
                float dx = ex - sx, dy = ey - sy, dz = ez - sz;
                float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (len < 0.001f) continue;
                dx /= len; dy /= len; dz /= len;
                lines.vertex(m, sx, sy, sz).color(h.r(), h.g(), h.b(), 0.85f).normal(n, dx, dy, dz).endVertex();
                lines.vertex(m, ex, ey, ez).color(h.r(), h.g(), h.b(), 0.85f).normal(n, dx, dy, dz).endVertex();
            }
        }
        buffers.endBatch(ModRenderTypes.THROUGH_WALLS_LINES);
    }

    private static void fillBox(VertexConsumer vc, Matrix4f m, AABB b, float r, float g, float bl, float a) {
        float x1 = (float) b.minX, y1 = (float) b.minY, z1 = (float) b.minZ;
        float x2 = (float) b.maxX, y2 = (float) b.maxY, z2 = (float) b.maxZ;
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

    @SubscribeEvent
    public static void onRenderHud(RenderGuiEvent.Post event) {
        if (!isEnabled() || !Config.HUD.get()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.options.renderDebug || mc.screen != null) return;
        List<Stat> list = stats;
        if (list.isEmpty()) return;

        GuiGraphics g = event.getGuiGraphics();
        int x = 6, y = 6;
        g.drawString(mc.font, "Block Vision", x, y, 0xFFFFFF, true);
        y += 11;
        int shown = Math.min(8, list.size());
        for (int i = 0; i < shown; i++) {
            Stat s = list.get(i);
            int rgb = displayColor(s.block());
            g.fill(x, y + 1, x + 7, y + 8, 0xFF000000 | rgb);
            String text = s.block().getName().getString() + " x" + s.count()
                    + "  (" + (int) Math.round(s.nearest()) + "m)";
            g.drawString(mc.font, text, x + 11, y, 0xFFFFFF, true);
            y += 10;
        }
        if (list.size() > shown) {
            g.drawString(mc.font, "+" + (list.size() - shown) + " more types", x + 11, y, 0xAAAAAA, true);
        }
    }
}
