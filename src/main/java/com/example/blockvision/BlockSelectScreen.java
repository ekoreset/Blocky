package com.example.blockvision;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import org.lwjgl.glfw.GLFW;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.Tags;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Two tabs: "Blocks" (search + pick blocks + colors) and "Settings".
 * Layout adapts to the window / GUI scale instead of assuming a fixed size.
 */
public class BlockSelectScreen extends Screen {
    private enum Tab { BLOCKS, SETTINGS }

    // remembered between openings
    private static Tab lastTab = Tab.BLOCKS;
    private static String lastSearch = "";
    private static boolean lastOnlySelected = false;

    private static final int ROW_H = 22;

    private final List<Block> all = new ArrayList<>();
    private List<Block> filtered = new ArrayList<>();
    private Tab tab = lastTab;
    private boolean onlySelected = lastOnlySelected;
    private EditBox search;
    private int scroll = 0;
    private boolean draggingScrollbar = false;

    // blocks-tab geometry
    private int left, right, top, bottom, rows;
    // settings-tab geometry
    private int helpY;

    public BlockSelectScreen() {
        super(Component.literal("Block Vision"));
        for (Block b : ForgeRegistries.BLOCKS.getValues()) {
            if (b == Blocks.AIR || b.defaultBlockState().isAir()) continue;
            all.add(b);
        }
        all.sort(Comparator.comparing(b -> String.valueOf(ForgeRegistries.BLOCKS.getKey(b))));
    }

    // ------------------------------------------------------------------
    // Building the screen
    // ------------------------------------------------------------------

    @Override
    protected void init() {
        // top bar: tabs + Done
        Button blocksTab = addRenderableWidget(Button.builder(Component.literal("Blocks"),
                b -> switchTab(Tab.BLOCKS)).bounds(width / 2 - 94, 6, 90, 20).build());
        Button settingsTab = addRenderableWidget(Button.builder(Component.literal("Settings"),
                b -> switchTab(Tab.SETTINGS)).bounds(width / 2 + 4, 6, 90, 20).build());
        blocksTab.active = tab != Tab.BLOCKS;
        settingsTab.active = tab != Tab.SETTINGS;
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
                .bounds(Math.max(width - 58, width / 2 + 98), 6, 52, 20).build());

        if (tab == Tab.BLOCKS) buildBlocksTab();
        else buildSettingsTab();
    }

    private void switchTab(Tab t) {
        tab = t;
        lastTab = t;
        rebuildWidgets();
    }

    private void buildBlocksTab() {
        int listW = Math.min(width - 30, 340);
        left = (width - listW) / 2;
        right = left + listW;

        search = new EditBox(font, left, 30, listW, 18, Component.literal("Search"));
        search.setHint(Component.literal("Search blocks or mods..."));
        search.setValue(lastSearch);
        search.setResponder(s -> {
            lastSearch = s;
            scroll = 0;
            refilter();
        });
        addRenderableWidget(search);
        setInitialFocus(search);

        int row1 = height - 48;
        int row2 = height - 26;
        top = 62;
        bottom = row1 - 6;
        rows = Math.max(1, (bottom - top) / ROW_H);

        int bw = (listW - 8) / 3;
        addRenderableWidget(Button.builder(Component.literal("All ores"), b -> {
            List<Block> ores = new ArrayList<>();
            for (Block bl : all) if (bl.defaultBlockState().is(Tags.Blocks.ORES)) ores.add(bl);
            Selection.addAll(ores);
        }).bounds(left, row1, bw, 20).build());
        addRenderableWidget(Button.builder(Component.literal("All chests"), b -> {
            List<Block> chests = new ArrayList<>();
            for (Block bl : all) if (isChestLike(bl)) chests.add(bl);
            Selection.addAll(chests);
        }).bounds(left + bw + 4, row1, bw, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Select shown"), b ->
                Selection.addAll(new ArrayList<>(filtered))).bounds(left + (bw + 4) * 2, row1, bw, 20).build());

        int hw = (listW - 4) / 2;
        addRenderableWidget(Button.builder(Component.literal("Clear all"), b -> {
            Selection.clear();
            refilter();
        }).bounds(left, row2, hw, 20).build());
        addRenderableWidget(Button.builder(onlyLabel(), b -> {
            onlySelected = !onlySelected;
            lastOnlySelected = onlySelected;
            b.setMessage(onlyLabel());
            scroll = 0;
            refilter();
        }).bounds(left + hw + 4, row2, hw, 20).build());

        refilter();
    }

    private Component onlyLabel() {
        return Component.literal("Selected only: " + (onlySelected ? "ON" : "OFF"));
    }

    private void buildSettingsTab() {
        int contentW = Math.min(width - 24, 300);
        int sx = (width - contentW) / 2;
        int half = (contentW - 4) / 2;
        int y = 36;

        addRenderableWidget(boolButton("Outlines", Config.ENABLED, sx, y, half));
        addRenderableWidget(Button.builder(styleLabel(), b -> {
            Config.Style[] v = Config.Style.values();
            Config.STYLE.set(v[(Config.STYLE.get().ordinal() + 1) % v.length]);
            Config.SPEC.save();
            b.setMessage(styleLabel());
        }).bounds(sx + half + 4, y, half, 20).build());
        y += 24;

        addRenderableWidget(boolButton("Tracers", Config.TRACERS, sx, y, half));
        addRenderableWidget(boolButton("Labels", Config.LABELS, sx + half + 4, y, half));
        y += 24;

        addRenderableWidget(boolButton("Hidden only", Config.HIDDEN_ONLY, sx, y, half));
        addRenderableWidget(boolButton("Full height", Config.FULL_HEIGHT, sx + half + 4, y, half));
        y += 24;

        addRenderableWidget(new RadiusSlider(sx, y, contentW));
        y += 28;

        addRenderableWidget(boolButton("Extended reach", Config.REACH_ENABLED, sx, y, contentW));
        y += 24;

        addRenderableWidget(new ReachSlider(sx, y, contentW));
        y += 30;

        helpY = y;
    }

    private Button boolButton(String label, ForgeConfigSpec.BooleanValue value, int x, int y, int w) {
        return Button.builder(boolLabel(label, value.get()), b -> {
            value.set(!value.get());
            Config.SPEC.save();
            b.setMessage(boolLabel(label, value.get()));
        }).bounds(x, y, w, 20).build();
    }

    private static Component boolLabel(String label, boolean on) {
        return Component.literal(label + ": " + (on ? "ON" : "OFF"));
    }

    private static Component styleLabel() {
        String s = Config.STYLE.get().name();
        return Component.literal("Style: " + s.charAt(0) + s.substring(1).toLowerCase(Locale.ROOT));
    }

    /** Chests, trapped chests, ender chests, barrels and modded chests (via class or forge tags). */
    private static boolean isChestLike(Block b) {
        if (b instanceof ChestBlock || b instanceof EnderChestBlock || b instanceof BarrelBlock) return true;
        var s = b.defaultBlockState();
        return s.is(Tags.Blocks.CHESTS) || s.is(Tags.Blocks.BARRELS);
    }

    // ------------------------------------------------------------------
    // Filtering / scrolling
    // ------------------------------------------------------------------

    private void refilter() {
        String q = search == null ? "" : search.getValue().toLowerCase(Locale.ROOT).trim();
        List<Block> out = new ArrayList<>();
        for (Block b : all) {
            if (onlySelected && !Selection.isSelected(b)) continue;
            if (!q.isEmpty()) {
                ResourceLocation id = ForgeRegistries.BLOCKS.getKey(b);
                String idStr = id == null ? "" : id.toString();
                if (!idStr.contains(q) && !b.getName().getString().toLowerCase(Locale.ROOT).contains(q)) continue;
            }
            out.add(b);
        }
        filtered = out;
        clampScroll();
    }

    private int maxScroll() {
        return Math.max(0, filtered.size() - rows);
    }

    private void clampScroll() {
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
    }

    // scrollbar track: just right of the list
    private int sbX() { return right + 4; }
    private int trackH() { return rows * ROW_H; }
    private int thumbH() {
        int total = Math.max(1, filtered.size());
        return Math.max(14, Math.min(trackH(), trackH() * rows / total));
    }
    private int thumbY() {
        int ms = maxScroll();
        if (ms == 0) return top;
        return top + (trackH() - thumbH()) * scroll / ms;
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        if (tab == Tab.BLOCKS) renderBlocks(g, mx, my);
        else renderSettings(g);
        super.render(g, mx, my, pt);
    }

    private void renderBlocks(GuiGraphics g, int mx, int my) {
        int listW = right - left;
        String hint = Selection.count() + " selected  -  click a block to pick it, click its color box to recolor";
        g.drawString(font, font.plainSubstrByWidth(hint, listW), left, 51, 0xAAAAAA);

        g.fill(left - 2, top - 2, right + 2, bottom + 2, 0x99000000);

        if (filtered.isEmpty()) {
            g.drawCenteredString(font, "No blocks match", (left + right) / 2, top + 12, 0xAAAAAA);
        }

        for (int i = 0; i < rows; i++) {
            int idx = scroll + i;
            if (idx >= filtered.size()) break;
            Block b = filtered.get(idx);
            int y = top + i * ROW_H;
            boolean sel = Selection.isSelected(b);
            boolean hover = mx >= left && mx < right && my >= y && my < y + ROW_H;

            if (sel) g.fill(left, y, right, y + ROW_H - 1, 0x8800AA00);
            else if (hover) g.fill(left, y, right, y + ROW_H - 1, 0x44FFFFFF);

            ItemStack stack = b.asItem() == Items.AIR ? ItemStack.EMPTY : new ItemStack(b);
            if (!stack.isEmpty()) g.renderItem(stack, left + 3, y + 3);

            ResourceLocation id = ForgeRegistries.BLOCKS.getKey(b);
            int textW = listW - 26 - 26;
            g.drawString(font, font.plainSubstrByWidth(b.getName().getString(), textW), left + 26, y + 3, 0xFFFFFF);
            g.drawString(font, font.plainSubstrByWidth(String.valueOf(id), textW), left + 26, y + 12, 0xAAAAAA);

            // color swatch (click to cycle)
            int sx = right - 20;
            g.fill(sx - 1, y + 4, sx + 13, y + 18, 0xFFFFFFFF);
            g.fill(sx, y + 5, sx + 12, y + 17, 0xFF000000 | ClientForgeEvents.displayColor(b));
        }

        // scrollbar
        if (maxScroll() > 0) {
            g.fill(sbX(), top, sbX() + 5, top + trackH(), 0x66000000);
            g.fill(sbX(), thumbY(), sbX() + 5, thumbY() + thumbH(), draggingScrollbar ? 0xFFFFFFFF : 0xFFAAAAAA);
        }
    }

    private void renderSettings(GuiGraphics g) {
        int cx = width / 2;
        g.drawCenteredString(font, "B opens this menu   -   V toggles outlines on/off", cx, helpY, 0xAAAAAA);
        g.drawCenteredString(font, "Hidden only: skip blocks that are already visible", cx, helpY + 12, 0xAAAAAA);
        g.drawCenteredString(font, "Full height: scan bedrock to sky in each chunk", cx, helpY + 24, 0xAAAAAA);
        g.drawCenteredString(font, "Reach works up to about 6 blocks (server limit)", cx, helpY + 36, 0xAAAAAA);
    }

    // ------------------------------------------------------------------
    // Input
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (tab == Tab.BLOCKS) {
            // scrollbar
            if (maxScroll() > 0 && mx >= sbX() - 2 && mx <= sbX() + 8 && my >= top && my < top + trackH()) {
                draggingScrollbar = true;
                dragScrollTo(my);
                return true;
            }
            // list rows
            if (mx >= left && mx < right && my >= top && my < top + rows * ROW_H) {
                int idx = scroll + (int) ((my - top) / ROW_H);
                if (idx >= 0 && idx < filtered.size()) {
                    Block b = filtered.get(idx);
                    if (mx >= right - 22) {
                        Selection.cycleColor(b);
                    } else {
                        Selection.toggle(b);
                        if (onlySelected) refilter();
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    private void dragScrollTo(double my) {
        int ms = maxScroll();
        if (ms == 0) return;
        double frac = (my - top - thumbH() / 2.0) / Math.max(1, trackH() - thumbH());
        scroll = (int) Math.round(Math.max(0, Math.min(1, frac)) * ms);
        clampScroll();
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (draggingScrollbar) {
            dragScrollTo(my);
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        draggingScrollbar = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (tab == Tab.BLOCKS) {
            scroll -= (int) Math.signum(delta) * 3;
            clampScroll();
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (super.keyPressed(key, scan, mods)) return true;
        if (tab == Tab.BLOCKS) {
            if (key == GLFW.GLFW_KEY_PAGE_DOWN) { scroll += rows; clampScroll(); return true; }
            if (key == GLFW.GLFW_KEY_PAGE_UP) { scroll -= rows; clampScroll(); return true; }
        }
        return false;
    }

    @Override
    public void onClose() {
        if (search != null) lastSearch = search.getValue();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------
    // Sliders
    // ------------------------------------------------------------------

    private static class RadiusSlider extends AbstractSliderButton {
        RadiusSlider(int x, int y, int w) {
            super(x, y, w, 20, Component.empty(), (Config.RADIUS_CHUNKS.get() - 1) / 15.0);
            updateMessage();
        }

        private int chunks() {
            return 1 + (int) Math.round(value * 15);
        }

        @Override
        protected void updateMessage() {
            int c = chunks();
            setMessage(Component.literal("Scan radius: " + c + (c == 1 ? " chunk" : " chunks")));
        }

        @Override
        protected void applyValue() {
            Config.RADIUS_CHUNKS.set(chunks());
        }

        @Override
        public void onRelease(double mx, double my) {
            super.onRelease(mx, my);
            Config.SPEC.save();
        }
    }

    private static class ReachSlider extends AbstractSliderButton {
        ReachSlider(int x, int y, int w) {
            super(x, y, w, 20, Component.empty(), (Config.REACH_DISTANCE.get() - 4.0) / 2.0);
            updateMessage();
        }

        private double blocks() {
            return 4.0 + Math.round(value * 4) / 2.0; // 4.0, 4.5, ... 6.0
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal("Reach: " + blocks() + " blocks"));
        }

        @Override
        protected void applyValue() {
            Config.REACH_DISTANCE.set(blocks());
        }

        @Override
        public void onRelease(double mx, double my) {
            super.onRelease(mx, my);
            Config.SPEC.save();
        }
    }
}
