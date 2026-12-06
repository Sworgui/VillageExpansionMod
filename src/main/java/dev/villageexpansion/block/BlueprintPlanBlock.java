package dev.villageexpansion.block;

import dev.villageexpansion.ai.SiteCommission;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.WorldView;

/**
 * A Planta de Obra depois de posta: uma folha no chão, fina como um tapete. Marca o lugar da obra para o
 * jogador e para os construtores.
 *
 * <p>Quebrar cancela a obra (ver {@link SiteCommission#onPlanBroken}). O mod, quando é ele quem tira o plano
 * (obra pronta, ou a construção precisando daquela célula), apaga primeiro o registro — então o cancelamento
 * só acontece quando quem quebrou foi alguém.
 */
public class BlueprintPlanBlock extends Block {
    private static final VoxelShape SHAPE = Block.createCuboidShape(0.0, 0.0, 0.0, 16.0, 1.0, 16.0);

    public BlueprintPlanBlock(Settings settings) {
        super(settings);
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext ctx) {
        return SHAPE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext ctx) {
        return SHAPE;
    }

    @Override
    protected boolean canPlaceAt(BlockState state, WorldView world, BlockPos pos) {
        return supported(world, pos);
    }

    private static boolean supported(WorldView world, BlockPos pos) {
        BlockPos below = pos.down();
        return world.getBlockState(below).isSideSolidFullSquare(world, below, Direction.UP);
    }

    @Override
    protected BlockState getStateForNeighborUpdate(BlockState state, Direction direction, BlockState neighborState,
                                                   WorldAccess world, BlockPos pos, BlockPos neighborPos) {
        if (direction == Direction.DOWN && !supported(world, pos)) {
            return net.minecraft.block.Blocks.AIR.getDefaultState();
        }
        return state;
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.isOf(newState.getBlock()) && world instanceof ServerWorld sw) {
            SiteCommission.onPlanBroken(sw, pos);
        }
        super.onStateReplaced(state, world, pos, newState, moved);
    }
}
