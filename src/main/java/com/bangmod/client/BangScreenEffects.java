package com.bangmod.client;

import com.bangmod.BangMod;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ComputeFovModifierEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Screen-level atmosphere for the person using Bang:
 * the view narrows slightly and the edges darken while preparing, then a short pulse on release.
 */
@Mod.EventBusSubscriber(modid = BangMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class BangScreenEffects {

    private BangScreenEffects() {}

    @SubscribeEvent
    public static void onFov(ComputeFovModifierEvent event) {
        if (event.getPlayer() != Minecraft.getInstance().player) return;
        BangClientState.Phase phase = BangClientState.phase();
        float factor = 1.0F;
        if (phase == BangClientState.Phase.CHARGING) {
            factor = 1.0F - 0.07F * BangClientState.raise(1.0F);   // focus in
        } else if (phase == BangClientState.Phase.FIRING) {
            factor = 1.03F;                                          // snap out on release
        }
        if (factor != 1.0F) {
            event.setNewFovModifier(event.getNewFovModifier() * factor);
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Pre event) {
        float pt = event.getPartialTick();
        float alpha = 0.0F;
        if (BangClientState.phase() == BangClientState.Phase.CHARGING) {
            alpha = 0.35F * BangClientState.raise(pt);
        }
        alpha = Math.max(alpha, 0.6F * BangClientState.flash(pt));
        if (alpha < 0.01F) return;

        BangTextures.ensureCreated();
        GuiGraphics g = event.getGuiGraphics();
        int w = event.getWindow().getGuiScaledWidth();
        int h = event.getWindow().getGuiScaledHeight();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.setColor(1.0F, 1.0F, 1.0F, Math.min(1.0F, alpha));
        g.blit(BangTextures.VIGNETTE, 0, 0, w, h, 0.0F, 0.0F, 128, 128, 128, 128);
        g.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }
}
