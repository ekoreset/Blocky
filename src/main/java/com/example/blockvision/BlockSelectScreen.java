package com.example.blockvision;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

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

public class BlockSelectScreen extends Screen {
    private static final int ROW_H = 22;
    private static final int LIST_W = 240;
    private static final int COL_W = 104;
    private static final int GAP = 8;

    private final List<Block> all = new ArrayList<>();
    private List<Block> filtered = new ArrayList<>();
    private EditBox search;
    private Button onlyBtn;
    private boolean onlySelected = false;
    private int scroll = 0;
    private int left, right, top, bottom, rows, helpY;

    public BlockSelectScreen() {
        super(Component.literal("Block Vision"));
    }

    @Override
    protected void init() {
        all.clear();
        for (Block b : ForgeRegistries.BLOCKS.getValues()) {
            if (b == Blocks.AIR || b.defaultBlockState().isAir()) continue;
            all.add(b);
        }
        all.sort(Comparator.comparing(b -> String.valueOf(ForgeRegistries.BLOCKS.getKey(b))));

        int totalW = LIST_W + GAP + COL_W * 2 + 4;
        left = Math.max(4, (width - totalW) / 2);
        right = left + LIST_W;
        top = 46;
        bottom = height - 14;
        rows = Math.max(1, (bottom - top) / ROW_H);

        search = new EditBox(font, left, 22, LIST_W, 18, Component.literal("Search"));
        search.setHint(Component.literal("Search blocks or mods..."));
        search.setResponder(s -> { scroll = 0; refilter(); });
        addRenderableWidget(search);
        setInitialFocus(search);

        int px = right + GAP;
        int rx = px + COL_W + 4;
        int fullW = COL_W * 2 + 4;
        int y = 22;

        addRenderableWidget(boolButton("Outlines", Config.ENABLED, px, y));
        addRenderableWidget(Button.builder(styleLabel(), b -> {
            Config.Style[] v = Config.Style.values();
            Config.STYLE.set(v[(Config.STYLE.get().ordinal() + 1) % v.length]);
            Config.SPEC.save();
            b.setMessage(styleLabel());
        }).bounds(rx, y, COL_W, 20).build());
        y += 22;

        addRenderableWidget(boolButton("Tracers", Config.TRACERS, px, y));
        addRenderableWidget(boolButton("Info HUD", Config.HUD, rx, y));
        y += 22;

        addRenderableWidget(boolButton("Hidden only", Config.HIDDEN_ONLY, px, y));
        onlyBtn = addRenderableWidget(Button.builder(Component.literal("Selected only: OFF"), b -> {
            onlySelected = !onlySelected;
            b.setMessage(Component.literal("Selected only: " + (onlySelected ? "ON" : "OFF")));
            scroll = 0;
            refilter();
        }).bounds(rx, y, COL_W, 20).build());
        y += 22;

        addRenderableWidget(new RadiusSlider(px, y, fullW));
        y += 22;

        addRenderableWidget(Button.builder(Component.literal("All ores"), b -> {
            List<Block> ores = new ArrayList<>();
            for (Block bl : all) if (bl.defaultBlockState().is(Tags.Blocks.ORES)) ores.add(bl);
            Selection.addAll(ores);
        }).bounds(px, y, COL_W, 20).build());
        addRenderableWidget(Button.builder(Component.literal("All chests"), b -> {
            List<Block> chests = new ArrayList<>();
            for (Block bl : all) if (isChestLike(bl)) chests.add(bl);
            Selection.addAll(chests);
        }).bounds(rx, y, COL_W, 20).build());
        y += 22;

        addRenderableWidget(Button.builder(Component.literal("Select shown"), b ->
                Selection.addAll(new ArrayList<>(filtered))).bounds(px, y, COL_W, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Clear all"), b -> {
            Selection.clear();
            refilter();
        }).bounds(rx, y, COL_W, 20).build());
        y += 22;

        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
                .bounds(px, y, fullW, 20).build());
        helpY = y + 28;

        refilter();
    }

    private Button boolButton(String label, ForgeConfigSpec.BooleanValue value, int x, int y) {
        return Button.builder(boolLabel(label, value.get()), b -> {
            value.set(!value.get());
            Config.SPEC.save();
            b.setMessage(boolLabel(label, value.get()));
        }).bounds(x, y, COL_W, 20).build();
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

    private void clampScroll() {
        int max = Math.max(0, filtered.size() - rows);
        if (scroll > max) scroll = max;
        if (scroll < 0) scroll = 0;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        g.drawString(font, "Block Vision", left, 8, 0xFFFFFF);
        g.drawString(font, filtered.size() + " blocks", left + 90, 8, 0xAAAAAA);
        g.fill(left - 2, top - 2, right + 2, bottom + 2, 0x99000000);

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
            int textW = LIST_W - 26 - 24;
            g.drawString(font, font.plainSubstrByWidth(b.getName().getString(), textW), left + 26, y + 3, 0xFFFFFF);
            g.drawString(font, font.plainSubstrByWidth(String.valueOf(id), textW), left + 26, y + 12, 0xAAAAAA);

            // color swatch (click to cycle)
            int sx = right - 20;
            g.fill(sx - 1, y + 4, sx + 13, y + 18, 0xFFFFFFFF);
            g.fill(sx, y + 5, sx + 12, y + 17, 0xFF000000 | ClientForgeEvents.displayColor(b));
        }

        super.render(g, mx, my, pt);

        int hx = right + GAP;
        g.drawString(font, "Click a block to select it", hx, helpY, 0xAAAAAA);
        g.drawString(font, "Click its color box to change color", hx, helpY + 10, 0xAAAAAA);
        g.drawString(font, "B = menu   V = quick on/off", hx, helpY + 20, 0xAAAAAA);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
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
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        scroll -= (int) Math.signum(delta) * 3;
        clampScroll();
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static class RadiusSlider extends AbstractSliderButton {
        RadiusSlider(int x, int y, int w) {
            super(x, y, w, 20, Component.empty(), (Config.RADIUS.get() - 4) / 60.0);
            updateMessage();
        }

        private int radius() {
            return 4 + (int) Math.round(value * 60);
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal("Scan radius: " + radius() + " blocks"));
        }

        @Override
        protected void applyValue() {
            Config.RADIUS.set(radius());
        }

        @Override
        public void onRelease(double mx, double my) {
            super.onRelease(mx, my);
            Config.SPEC.save();
        }
    }
}
