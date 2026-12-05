package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * Pilar temporário de terra: o construtor sobe colocando um bloco sob os próprios pés (como um jogador faz) para
 * alcançar o alto de uma árvore ou a parte alta de uma obra, e desce desfazendo o pilar e recuperando os blocos.
 * Com isso ele não depende de teletransporte, que fica só como último recurso.
 */
final class Pillar {
    enum Status { RUNNING, ARRIVED, FAILED }

    /** Blocos aceitáveis para o pilar, do mais descartável ao menos (areia e cascalho ficam de fora: caem). */
    private static final List<String> MATERIALS = List.of("minecraft:dirt", "minecraft:coarse_dirt",
            "minecraft:cobblestone", "minecraft:cobbled_deepslate", "minecraft:andesite", "minecraft:diorite",
            "minecraft:granite", "minecraft:tuff", "minecraft:stone", "minecraft:netherrack");

    static final int MAX_HEIGHT = 24;

    private final BuilderController c;
    private final List<BlockPos> blocks = new ArrayList<>();
    private long nextAt;

    Pillar(BuilderController c) {
        this.c = c;
    }

    boolean empty() {
        return blocks.isEmpty();
    }

    int height() {
        return blocks.size();
    }

    /** Há material de sobra (sem roubar o da obra) para subir? */
    boolean hasMaterial() {
        return material() != null;
    }

    private String material() {
        for (String id : MATERIALS) {
            if (MineWork.spare(c, id) > 0) {
                Identifier i = Identifier.tryParse(id);
                if (i != null && Registries.BLOCK.containsId(i)) {
                    return id;
                }
            }
        }
        return null;
    }

    private boolean free(BlockPos p) {
        BlockState s = c.world.getBlockState(p);
        return (s.isAir() || s.isReplaceable()) && s.getFluidState().isEmpty();
    }

    /** Sobe um bloco por vez até o alvo entrar no alcance. */
    Status raise(BlockPos target, double reach, long now) {
        if (c.v.getEyePos().squaredDistanceTo(Vec3d.ofCenter(target)) <= reach * reach) {
            return Status.ARRIVED;
        }
        if (blocks.size() >= MAX_HEIGHT) {
            return Status.FAILED;
        }
        if (now < nextAt) {
            return Status.RUNNING;
        }
        BlockPos feet = c.v.getBlockPos();
        if (feet.getY() > target.getY() + 2) {
            return Status.FAILED; // já passou da altura: o problema é horizontal, não vertical
        }
        if (!free(feet) || !free(feet.up(2))) {
            return Status.FAILED;
        }
        String item = material();
        if (item == null) {
            return Status.FAILED;
        }
        Identifier id = Identifier.tryParse(item);
        if (id == null || !c.consume(item, 1)) {
            return Status.FAILED;
        }
        c.world.setBlockState(feet, Registries.BLOCK.get(id).getDefaultState(), Block.NOTIFY_ALL);
        c.v.getNavigation().stop();
        c.v.requestTeleport(feet.getX() + 0.5, feet.getY() + 1, feet.getZ() + 0.5);
        c.v.swingHand(Hand.MAIN_HAND);
        blocks.add(feet.toImmutable());
        nextAt = now + 8;
        c.progress();
        return Status.RUNNING;
    }

    /** Sobe até ficar no nível {@code targetY} (usado para sair de um buraco: o pilar tapa o buraco). */
    Status raiseTo(int targetY, long now) {
        if (c.v.getBlockY() >= targetY) {
            return Status.ARRIVED;
        }
        BlockPos above = c.v.getBlockPos().up(targetY - c.v.getBlockY() + 1);
        return raise(above, 1.0, now);
    }

    /** Desce desfazendo o pilar, um bloco por vez, guardando o material de volta. */
    Status lower(long now) {
        if (blocks.isEmpty()) {
            return Status.ARRIVED;
        }
        if (now < nextAt) {
            return Status.RUNNING;
        }
        BlockPos p = blocks.remove(blocks.size() - 1);
        take(p);
        if (c.v.getBlockY() > p.getY()) {
            c.v.requestTeleport(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
        }
        nextAt = now + 6;
        c.progress();
        return blocks.isEmpty() ? Status.ARRIVED : Status.RUNNING;
    }

    /** Desfaz o pilar inteiro de uma vez (quando a obra termina ou o construtor vai embora). */
    void dismantleNow() {
        for (int i = blocks.size() - 1; i >= 0; i--) {
            take(blocks.get(i));
        }
        blocks.clear();
    }

    private void take(BlockPos p) {
        BlockState s = c.world.getBlockState(p);
        if (s.isAir()) {
            return;
        }
        for (ItemStack d : Block.getDroppedStacks(s, c.world, p, c.world.getBlockEntity(p), c.v,
                c.v.getMainHandStack())) {
            c.receive(Tools.idOf(d), d.getCount());
        }
        c.world.breakBlock(p, false, c.v);
    }

    /** Chão firme ao lado da coluna do alvo, de onde dá para levantar o pilar. */
    static BlockPos footFor(BuilderController c, BlockPos target) {
        for (int r = 1; r <= 2; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    BlockPos g = c.groundPoint(target.getX() + dx, target.getZ() + dz);
                    if (g != null && g.getY() <= target.getY() && target.getY() - g.getY() <= MAX_HEIGHT) {
                        return g;
                    }
                }
            }
        }
        return null;
    }

    static boolean enabled() {
        return ModConfig.pillarEnabled;
    }
}
