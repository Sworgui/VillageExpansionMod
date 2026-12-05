package dev.villageexpansion.block;

import dev.villageexpansion.ModContent;
import dev.villageexpansion.item.BlueprintItem;
import dev.villageexpansion.net.ModNet;
import dev.villageexpansion.core.PlanCatalog;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/**
 * Mesa de Planejamento: papel e redstone entram, Planta de Obra sai. As três ofertas são determinísticas pelo
 * lugar da mesa e pelo jogador, e mudam quando uma planta é retirada — como a mesa de encantamento.
 * O jogador não sabe o que vai sair: vê um rabisco e uma dica.
 */
public class PlanningTable extends Block {
    public PlanningTable(Settings settings) {
        super(settings);
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player,
                                 BlockHitResult hit) {
        if (world.isClient) {
            return ActionResult.SUCCESS;
        }
        if (player instanceof ServerPlayerEntity sp) {
            open(sp, pos);
        }
        return ActionResult.CONSUME;
    }

    /** Semente das ofertas: muda de mesa para mesa e sempre que uma planta é retirada dali. */
    private static long seed(World world, BlockPos pos, PlayerEntity player) {
        long uses = world.getTime() / 24000L; // muda de dia em dia, para a mesa não ficar eterna
        return pos.asLong() * 31L + player.getUuid().getLeastSignificantBits() + uses;
    }

    public static void open(ServerPlayerEntity player, BlockPos pos) {
        World world = player.getWorld();
        if (!world.getBlockState(pos).isOf(ModContent.PLANNING_TABLE)) {
            return;
        }
        int paper = count(player.getInventory(), Items.PAPER);
        int redstone = count(player.getInventory(), Items.REDSTONE);
        List<PlanCatalog.Entry> offers = PlanCatalog.offers(seed(world, pos, player));
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < offers.size(); i++) {
            PlanCatalog.Entry p = offers.get(i);
            boolean can = paper >= PlanCatalog.paperCost() && redstone >= p.redstone();
            lines.add(p.id() + "|" + p.redstone() + "|" + p.hintKey() + "|"
                    + PlanCatalog.galactic(p.id(), i) + "|" + (can ? 1 : 0));
        }
        ModNet.send(player, new ModNet.PlanOptionsS2C(pos, lines));
    }

    /** Escolha confirmada pelo cliente: cobra os itens e entrega a planta. */
    public static void pick(ServerPlayerEntity player, BlockPos pos, int index) {
        World world = player.getWorld();
        if (!player.getBlockPos().isWithinDistance(pos, 8) || !world.getBlockState(pos).isOf(ModContent.PLANNING_TABLE)) {
            return;
        }
        List<PlanCatalog.Entry> offers = PlanCatalog.offers(seed(world, pos, player));
        if (index < 0 || index >= offers.size()) {
            return;
        }
        PlanCatalog.Entry plan = offers.get(index);
        if (count(player.getInventory(), Items.PAPER) < PlanCatalog.paperCost()
                || count(player.getInventory(), Items.REDSTONE) < plan.redstone()) {
            player.sendMessage(Text.translatable("message.villageexpansion.plan_cost"), true);
            return;
        }
        take(player.getInventory(), Items.PAPER, PlanCatalog.paperCost());
        take(player.getInventory(), Items.REDSTONE, plan.redstone());
        ItemStack stack = BlueprintItem.of(plan);
        if (!player.getInventory().insertStack(stack)) {
            player.dropItem(stack, false);
        }
        world.playSound(null, pos, SoundEvents.BLOCK_ENCHANTMENT_TABLE_USE, SoundCategory.BLOCKS, 0.8f, 1.0f);
        player.sendMessage(Text.translatable("message.villageexpansion.plan_done",
                Text.translatable(plan.nameKey())), true);
        open(player, pos);
    }

    private static int count(PlayerInventory inv, net.minecraft.item.Item item) {
        int n = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.getItem() == item) {
                n += s.getCount();
            }
        }
        return n;
    }

    private static void take(PlayerInventory inv, net.minecraft.item.Item item, int n) {
        int left = n;
        for (int i = 0; i < inv.size() && left > 0; i++) {
            ItemStack s = inv.getStack(i);
            if (s.getItem() != item) {
                continue;
            }
            int t = Math.min(left, s.getCount());
            s.decrement(t);
            left -= t;
        }
        inv.markDirty();
    }
}
