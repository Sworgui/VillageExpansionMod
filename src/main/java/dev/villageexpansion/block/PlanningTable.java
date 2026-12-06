package dev.villageexpansion.block;

import dev.villageexpansion.screen.PlanningScreenHandler;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.ScreenHandlerContext;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/**
 * Mesa de Planejamento: papel e redstone entram, Planta de Obra sai. A tela é a mesma ideia da Mesa de
 * Encantamento — slots para o material e três ofertas que o jogador não consegue ler, só adivinhar pela dica.
 */
public class PlanningTable extends Block {
    private static final Text TITLE = Text.translatable("screen.villageexpansion.planning");

    public PlanningTable(Settings settings) {
        super(settings);
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player,
                                 BlockHitResult hit) {
        if (world.isClient) {
            return ActionResult.SUCCESS;
        }
        player.openHandledScreen(factory(world, pos));
        return ActionResult.CONSUME;
    }

    private static NamedScreenHandlerFactory factory(World world, BlockPos pos) {
        return new SimpleNamedScreenHandlerFactory(
                (syncId, inv, p) -> new PlanningScreenHandler(syncId, inv, ScreenHandlerContext.create(world, pos)),
                TITLE);
    }

    @Override
    protected NamedScreenHandlerFactory createScreenHandlerFactory(BlockState state, World world, BlockPos pos) {
        return factory(world, pos);
    }
}
