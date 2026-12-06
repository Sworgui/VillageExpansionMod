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
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/**
 * Com uma Planta de Obra na mão, desenha no chão a quadrícula X por Z que a construção vai ocupar — uma
 * célula por bloco, rente ao chão, verde quando dá para pôr ali e vermelha quando não dá. Sem mirar em bloco
 * nenhum, o destaque some.
 */
public final class PlanHighlight {
    private PlanHighlight() {
    }

    /** Espessura das linhas da grade, em blocos. */
    private static final double LINE = 0.03;
    /** Quanto a grade flutua acima do chão, para não brigar com a textura do bloco. */
    private static final double LIFT = 0.02;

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
            MatrixStack m = ctx.matrixStack();
            if (m == null) {
                return;
            }
            int sx = BlueprintItem.sizeX(stack);
            int sz = BlueprintItem.sizeZ(stack);
            BlockPos base = bh.getBlockPos().up();
            double y = base.getY() + LIFT;
            double x0 = base.getX() - sx / 2.0 + 0.5;
            double z0 = base.getZ() - sz / 2.0 + 0.5;
            boolean ground = bh.getSide() == Direction.UP;
            float r = ground ? 0.30f : 0.95f;
            float g = ground ? 0.95f : 0.25f;
            float b = ground ? 0.45f : 0.25f;

            Vec3d cam = ctx.camera().getPos();
            VertexConsumer lines = ctx.consumers().getBuffer(RenderLayer.getLines());
            m.push();
            m.translate(-cam.x, -cam.y, -cam.z);
            // a grade é feita de barras finas e achatadas: uma por linha, em vez de uma caixa por célula
            for (int i = 0; i <= sx; i++) {
                double x = x0 + i;
                boolean edge = i == 0 || i == sx;
                WorldRenderer.drawBox(m, lines, x - LINE, y, z0, x + LINE, y + LINE, z0 + sz,
                        r, g, b, edge ? 0.95f : 0.45f);
            }
            for (int k = 0; k <= sz; k++) {
                double z = z0 + k;
                boolean edge = k == 0 || k == sz;
                WorldRenderer.drawBox(m, lines, x0, y, z - LINE, x0 + sx, y + LINE, z + LINE,
                        r, g, b, edge ? 0.95f : 0.45f);
            }
            m.pop();
        });
    }
}
