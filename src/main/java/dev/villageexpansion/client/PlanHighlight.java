package dev.villageexpansion.client;

import dev.villageexpansion.ModContent;
import dev.villageexpansion.item.BlueprintItem;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * Com uma Planta de Obra na mão, mostra no chão a área X por Z que a construção vai ocupar. Sem mirar em
 * bloco nenhum, o destaque some.
 */
public final class PlanHighlight {
    private PlanHighlight() {
    }

    public static void register() {
        WorldRenderEvents.AFTER_TRANSLUCENT.register(ctx -> {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player == null || mc.world == null) {
                return;
            }
            ItemStack stack = mc.player.getMainHandStack();
            if (!stack.isOf(ModContent.BLUEPRINT)) {
                stack = mc.player.getOffHandStack();
                if (!stack.isOf(ModContent.BLUEPRINT)) {
                    return;
                }
            }
            HitResult hit = mc.crosshairTarget;
            if (!(hit instanceof BlockHitResult bh) || hit.getType() != HitResult.Type.BLOCK) {
                return;
            }
            int sx = BlueprintItem.sizeX(stack);
            int sz = BlueprintItem.sizeZ(stack);
            BlockPos base = bh.getBlockPos().up();
            double x0 = base.getX() - sx / 2.0 + 0.5;
            double z0 = base.getZ() - sz / 2.0 + 0.5;
            Vec3d cam = ctx.camera().getPos();
            MatrixStack m = ctx.matrixStack();
            if (m == null) {
                return;
            }
            VertexConsumer lines = ctx.consumers().getBuffer(RenderLayer.getLines());
            m.push();
            m.translate(-cam.x, -cam.y, -cam.z);
            boolean ground = bh.getSide() == net.minecraft.util.math.Direction.UP;
            float r = ground ? 0.35f : 0.9f;
            float g = ground ? 0.9f : 0.3f;
            WorldRenderer.drawBox(m, lines, x0, base.getY(), z0, x0 + sx, base.getY() + 0.05, z0 + sz,
                    r, g, 0.35f, 0.9f);
            m.pop();
        });
    }
}
