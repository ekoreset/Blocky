package com.example.blockvision;

import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Client-side only. Raises the local player's block/entity reach attributes so you can aim at and
 * interact with things further away. The server still has the final say on how far it accepts.
 */
@Mod.EventBusSubscriber(modid = BlockVision.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public class ClientReach {
    private static final UUID MODIFIER_ID = UUID.fromString("c6a4b3f0-5d2e-4a11-9b7e-3f2a1d8e9c01");

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || player.tickCount % 10 != 0) return;

        boolean on = Config.REACH_ENABLED.get();
        double target = Config.REACH_DISTANCE.get();
        apply(player.getAttribute(ForgeMod.BLOCK_REACH.get()), on, target);
        apply(player.getAttribute(ForgeMod.ENTITY_REACH.get()), on, target);
    }

    private static void apply(AttributeInstance inst, boolean on, double target) {
        if (inst == null) return;
        AttributeModifier existing = inst.getModifier(MODIFIER_ID);
        // current value without our own modifier (includes e.g. the creative-mode bonus)
        double current = inst.getValue() - (existing == null ? 0 : existing.getAmount());
        double extra = on ? target - current : 0;

        if (extra <= 0.0001) {
            if (existing != null) inst.removeModifier(MODIFIER_ID);
            return;
        }
        if (existing != null) {
            if (Math.abs(existing.getAmount() - extra) < 0.0001) return;
            inst.removeModifier(MODIFIER_ID);
        }
        inst.addTransientModifier(new AttributeModifier(
                MODIFIER_ID, "Block Vision reach", extra, AttributeModifier.Operation.ADDITION));
    }
}
