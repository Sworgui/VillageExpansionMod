package dev.villageexpansion.block;

import dev.villageexpansion.net.ModNet;
import dev.villageexpansion.report.Report;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Mesa do Construtor: local de trabalho da profissão e, para o jogador, o quadro de obras da vila. */
public class BuildersTable extends Block {
    public BuildersTable(Settings settings) {
        super(settings);
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player,
                                 BlockHitResult hit) {
        if (world.isClient) {
            return ActionResult.SUCCESS;
        }
        if (player instanceof ServerPlayerEntity sp && world instanceof ServerWorld sw) {
            ModNet.send(sp, new ModNet.ReportS2C(Report.build(sw, pos)));
        }
        return ActionResult.CONSUME;
    }
}
