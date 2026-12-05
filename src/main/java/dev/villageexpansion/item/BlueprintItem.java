package dev.villageexpansion.item;

import dev.villageexpansion.ai.SiteCommission;
import dev.villageexpansion.core.PlanCatalog;
import java.util.List;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/**
 * Planta de Obra: o papel que o jogador usa para encomendar uma construção. Posto no chão, entra na fila dos
 * construtores — com a marca de quem pediu. Só vai no chão: parede e teto não valem.
 */
public class BlueprintItem extends Item {
    private static final String KEY_PLAN = "villageexpansion_plan";
    private static final String KEY_SX = "villageexpansion_sx";
    private static final String KEY_SZ = "villageexpansion_sz";

    public BlueprintItem(Settings settings) {
        super(settings);
    }

    /** Papel com a obra escolhida já gravada. */
    public static ItemStack of(PlanCatalog.Entry plan) {
        ItemStack st = new ItemStack(dev.villageexpansion.ModContent.BLUEPRINT);
        NbtCompound nbt = new NbtCompound();
        nbt.putString(KEY_PLAN, plan.id());
        // tamanho aproximado, só para o destaque no mundo; o tamanho real vem do template na hora de construir
        nbt.putInt(KEY_SX, plan.job() ? 9 : 7);
        nbt.putInt(KEY_SZ, plan.job() ? 9 : 7);
        st.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(nbt));
        st.set(DataComponentTypes.CUSTOM_NAME, Text.translatable("item.villageexpansion.blueprint.named",
                Text.translatable(plan.nameKey())).formatted(Formatting.AQUA));
        return st;
    }

    public static String planOf(ItemStack st) {
        NbtComponent c = st.get(DataComponentTypes.CUSTOM_DATA);
        return c == null ? "" : c.copyNbt().getString(KEY_PLAN);
    }

    public static int sizeX(ItemStack st) {
        NbtComponent c = st.get(DataComponentTypes.CUSTOM_DATA);
        int n = c == null ? 0 : c.copyNbt().getInt(KEY_SX);
        return n <= 0 ? 7 : n;
    }

    public static int sizeZ(ItemStack st) {
        NbtComponent c = st.get(DataComponentTypes.CUSTOM_DATA);
        int n = c == null ? 0 : c.copyNbt().getInt(KEY_SZ);
        return n <= 0 ? 7 : n;
    }

    @Override
    public ActionResult useOnBlock(ItemUsageContext context) {
        if (context.getSide() != Direction.UP) {
            // parede e teto não servem de terreno
            if (context.getPlayer() != null) {
                context.getPlayer().sendMessage(Text.translatable("message.villageexpansion.plan_ground"), true);
            }
            return ActionResult.FAIL;
        }
        if (context.getWorld().isClient) {
            return ActionResult.SUCCESS;
        }
        PlayerEntity player = context.getPlayer();
        if (!(context.getWorld() instanceof ServerWorld world) || !(player instanceof ServerPlayerEntity sp)) {
            return ActionResult.FAIL;
        }
        ItemStack stack = context.getStack();
        PlanCatalog.Entry plan = PlanCatalog.byId(planOf(stack));
        if (plan == null) {
            sp.sendMessage(Text.translatable("message.villageexpansion.plan_blank"), true);
            return ActionResult.FAIL;
        }
        BlockPos ground = context.getBlockPos().up();
        String problem = SiteCommission.commission(world, sp, ground, plan);
        if (problem != null) {
            sp.sendMessage(Text.literal(problem), true);
            return ActionResult.FAIL;
        }
        world.playSound(null, ground, SoundEvents.ENTITY_VILLAGER_WORK_MASON, SoundCategory.BLOCKS, 0.9f, 1.0f);
        sp.sendMessage(Text.translatable("message.villageexpansion.plan_placed",
                Text.translatable(plan.nameKey())), false);
        stack.decrement(1);
        return ActionResult.CONSUME;
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        PlanCatalog.Entry plan = PlanCatalog.byId(planOf(stack));
        if (plan == null) {
            tooltip.add(Text.translatable("item.villageexpansion.blueprint.blank").formatted(Formatting.GRAY));
            return;
        }
        tooltip.add(Text.translatable(plan.nameKey()).formatted(Formatting.WHITE));
        tooltip.add(Text.translatable("item.villageexpansion.blueprint.size",
                sizeX(stack), sizeZ(stack)).formatted(Formatting.DARK_GRAY));
        tooltip.add(Text.translatable("item.villageexpansion.blueprint.use").formatted(Formatting.DARK_GRAY));
    }
}
