package com.bangmod.client;

import com.bangmod.BangMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * First-person finger gun. Replaces the main-hand render while Bang is being prepared or fired:
 * the player's own arm (with their skin) rises into an aiming pose, an index finger extends
 * forward and a thumb rises, then it flicks up on release.
 */
@Mod.EventBusSubscriber(modid = BangMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class BangHandRenderer {

    // Poses in first-person view space (x = right, y = up, -z = forward). Written for the right hand.
    private static final Vector3f HAND_AIM = new Vector3f(0.22F, -0.22F, -0.75F);
    private static final Vector3f HAND_LOW = new Vector3f(0.42F, -0.95F, -0.55F);
    private static final Vector3f DIR_AIM = new Vector3f(-0.08F, 0.07F, -1.0F);
    private static final Vector3f DIR_LOW = new Vector3f(-0.02F, -0.75F, -1.0F);

    /** Max flick angle (degrees) when firing. */
    private static final float RECOIL_DEGREES = 18.0F;

    private static ModelPart rightIndex, rightThumb, leftIndex, leftThumb;

    private BangHandRenderer() {}

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!BangClientState.isAnimating()) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;

        event.setCanceled(true);
        if (player.isInvisible()) return;

        float pt = event.getPartialTick();
        float raise = BangClientState.raise(pt);
        float recoil = BangClientState.recoil(pt);
        float holding = BangClientState.holding(pt);

        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        float s = right ? 1.0F : -1.0F;
        boolean slim = "slim".equals(player.getModelName());

        // Blend from lowered to aiming
        Vector3f hand = mirror(HAND_LOW, s).lerp(mirror(HAND_AIM, s), raise);
        // Slow breathing while holding the pose
        hand.y += Mth.sin((player.tickCount + pt) * 0.12F) * 0.004F * holding;

        Quaternionf q = basis(mirror(DIR_LOW, s)).slerp(basis(mirror(DIR_AIM, s)), raise);

        // Point on the arm model that should sit at `hand` (the fist), in model units
        float cx = (slim ? 0.5F : 1.0F) * -s;           // centre of the arm box
        float pivotX = -5.0F * s;                        // shoulder pivot of the player model
        Vector3f handLocal = new Vector3f((pivotX + cx) / 16.0F, 12.0F / 16.0F, 0.0F);
        Vector3f offset = new Vector3f(hand).sub(q.transform(new Vector3f(handLocal)));

        PoseStack ps = event.getPoseStack();
        MultiBufferSource buffers = event.getMultiBufferSource();
        int light = event.getPackedLight();

        ps.pushPose();
        // Firing flick: rotate up around the fist, with a small push back
        ps.translate(hand.x, hand.y, hand.z + 0.06F * recoil);
        ps.mulPose(Axis.XP.rotationDegrees(RECOIL_DEGREES * recoil));
        ps.translate(-hand.x, -hand.y, -hand.z);
        ps.translate(offset.x, offset.y, offset.z);
        ps.mulPose(q);

        PlayerRenderer renderer = (PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(player);
        if (right) {
            renderer.renderRightHand(ps, buffers, light, player);
        } else {
            renderer.renderLeftHand(ps, buffers, light, player);
        }

        // Index finger and thumb, textured from the hand area of the player's skin
        ensureFingers();
        ModelPart arm = right ? renderer.getModel().rightArm : renderer.getModel().leftArm;
        ModelPart index = right ? rightIndex : leftIndex;
        ModelPart thumb = right ? rightThumb : leftThumb;
        float indexOut = smoothstep(0.35F, 0.9F, raise);
        float thumbOut = smoothstep(0.5F, 1.0F, raise);
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(player.getSkinTextureLocation()));

        ps.pushPose();
        arm.translateAndRotate(ps);
        if (indexOut > 0.01F) {
            ps.pushPose();
            ps.translate(cx / 16.0F, 10.0F / 16.0F, -1.0F / 16.0F);
            ps.scale(1.0F, indexOut, 1.0F);
            index.render(ps, vc, light, OverlayTexture.NO_OVERLAY);
            ps.popPose();
        }
        if (thumbOut > 0.01F) {
            ps.pushPose();
            ps.translate(cx / 16.0F, 8.0F / 16.0F, -2.0F / 16.0F);
            ps.scale(1.0F, 1.0F, thumbOut);
            thumb.render(ps, vc, light, OverlayTexture.NO_OVERLAY);
            ps.popPose();
        }
        ps.popPose();

        ps.popPose();
    }

    /** Rotation that points the arm's length along `dir` with its front face (and thumb) facing up. */
    private static Quaternionf basis(Vector3f dir) {
        Vector3f f = new Vector3f(dir).normalize();
        Vector3f up = new Vector3f(0.0F, 1.0F, 0.0F);
        float d = up.dot(f);
        up.sub(new Vector3f(f).mul(d)).normalize();
        Vector3f z = new Vector3f(up).negate();
        Vector3f x = new Vector3f(f).cross(z);
        return new Quaternionf().setFromNormalized(new Matrix3f(x, f, z));
    }

    private static Vector3f mirror(Vector3f v, float s) {
        return new Vector3f(v.x * s, v.y, v.z);
    }

    private static float smoothstep(float a, float b, float x) {
        float t = Mth.clamp((x - a) / (b - a), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static void ensureFingers() {
        if (rightIndex != null) return;
        // UVs point at the lower front of each arm on a 64x64 skin (the hand), so the fingers match the skin
        rightIndex = finger(44, 28);
        rightThumb = thumb(42, 29);
        leftIndex = finger(36, 60);
        leftThumb = thumb(34, 61);
    }

    private static ModelPart finger(int u, int v) {
        MeshDefinition mesh = new MeshDefinition();
        mesh.getRoot().addOrReplaceChild("part",
                CubeListBuilder.create().texOffs(u, v).addBox(-0.5F, 0.0F, -0.5F, 1.0F, 3.0F, 1.0F), PartPose.ZERO);
        return LayerDefinition.create(mesh, 64, 64).bakeRoot().getChild("part");
    }

    private static ModelPart thumb(int u, int v) {
        MeshDefinition mesh = new MeshDefinition();
        mesh.getRoot().addOrReplaceChild("part",
                CubeListBuilder.create().texOffs(u, v).addBox(-0.5F, -0.5F, -2.0F, 1.0F, 1.0F, 2.0F), PartPose.ZERO);
        return LayerDefinition.create(mesh, 64, 64).bakeRoot().getChild("part");
    }
}
