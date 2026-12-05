package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.core.MiningMath;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * Quebra de um bloco-alvo. O progresso é acumulado por bloco (mapa) e calculado pelo tempo decorrido,
 * logo não reinicia com empurrões, recálculo de rota ou troca de posição. Se a linha de visão estiver
 * bloqueada por um bloco sólido (ex.: terra sobre a pedra), esse bloco é escavado primeiro.
 */
final class MineSession {
    enum Result { RUNNING, DONE, FAILED }

    private final BuilderController c;
    final BlockPos target;
    private final Block expected;
    private final boolean wantDrops;
    boolean needsTool;
    String failReason = "";

    private final Map<Long, Float> progress = new HashMap<>();
    private final Set<Long> badStands = new HashSet<>();
    private BlockPos stand;
    private int approachFails;
    private long approachSince;
    private long lastTick;
    private BlockPos animPos;
    private int animStage = -1;

    MineSession(BuilderController c, BlockPos target, Block expected, boolean wantDrops) {
        this.c = c;
        this.target = target.toImmutable();
        this.expected = expected;
        this.wantDrops = wantDrops;
    }

    float percent() {
        BlockPos p = animPos != null ? animPos : target;
        return progress.getOrDefault(p.asLong(), 0f) * 100f;
    }

    void cleanup() {
        if (animPos != null) {
            c.world.setBlockBreakingInfo(c.v.getId(), animPos, -1);
            animPos = null;
            animStage = -1;
        }
    }

    Result tick() {
        ServerWorld w = c.world;
        VillagerEntity v = c.v;
        long now = w.getTime();
        BlockState ts = w.getBlockState(target);
        if (ts.isAir() || ts.getBlock() != expected) {
            cleanup();
            return Result.DONE;
        }
        Vec3d eye = v.getEyePos();
        BlockPos cur = target;
        double reach = ModConfig.mineReach;
        BlockPos blocker = Stand.blocker(w, v, eye, target);
        if (blocker != null && eye.squaredDistanceTo(Vec3d.ofCenter(blocker)) <= reach * reach) {
            BlockState bs = w.getBlockState(blocker);
            if (Natural.diggable(bs) && bs.getHardness(w, blocker) >= 0) {
                cur = blocker;
            } else if (eye.squaredDistanceTo(Vec3d.ofCenter(target)) <= reach * reach) {
                // há uma construção entre o villager e o alvo: não a derruba, tenta outro lado
                if (stand != null) {
                    badStands.add(stand.asLong());
                }
                badStands.add(v.getBlockPos().asLong());
                stand = null;
                approachFails++;
                if (approachFails >= 3) {
                    failReason = "caminho bloqueado por construção";
                    cleanup();
                    return Result.FAILED;
                }
                return approach(target, now);
            }
        }
        if (eye.squaredDistanceTo(Vec3d.ofCenter(cur)) > reach * reach) {
            return approach(cur, now);
        }
        // em alcance: fica parado e minera
        c.nav.clear();
        approachSince = 0;
        c.setState(dev.villageexpansion.core.BuilderState.GATHERING_RESOURCE);
        BlockState cs = w.getBlockState(cur);
        float hardness = cs.getHardness(w, cur);
        if (hardness < 0) {
            failReason = "bloco indestrutível";
            cleanup();
            return Result.FAILED;
        }
        c.equipForBlock(cs);
        ItemStack hand = v.getMainHandStack();
        boolean harvest = !cs.isToolRequired() || hand.isSuitableFor(cs);
        if (wantDrops && cs.isToolRequired() && !harvest && cur.equals(target)) {
            needsTool = true;
            failReason = "ferramenta insuficiente para " + Tools.idOf(new ItemStack(cs.getBlock().asItem()));
            cleanup();
            return Result.FAILED;
        }
        if (animPos != null && !animPos.equals(cur)) {
            w.setBlockBreakingInfo(v.getId(), animPos, -1);
            animStage = -1;
        }
        animPos = cur.toImmutable();
        float speed = hand.getMiningSpeedMultiplier(cs) * ModConfig.mineSpeedMultiplier;
        float delta = MiningMath.breakDeltaPerTick(hardness, speed, harvest);
        long elapsed = lastTick == 0 ? 1 : Math.min(5, now - lastTick);
        lastTick = now;
        float p = MiningMath.advance(progress.getOrDefault(cur.asLong(), 0f), delta, elapsed);
        progress.put(cur.asLong(), p);
        v.getLookControl().lookAt(Vec3d.ofCenter(cur));
        if (now % 6 == 0) {
            v.swingHand(Hand.MAIN_HAND);
        }
        int stage = Math.min(9, (int) (p * 10));
        if (stage != animStage) {
            animStage = stage;
            w.setBlockBreakingInfo(v.getId(), cur, stage);
            c.progress();
        }
        if (p < 1f) {
            return Result.RUNNING;
        }
        // quebra (no subsolo, antes veda água/lava encostadas e depois deixa uma placa sem texto)
        List<MineHazards.Sign> signs = List.of();
        if (MineHazards.underground(w, cur)) {
            MineHazards.Prep prep = MineHazards.prepare(c, cur);
            if (!prep.ok()) {
                failReason = "sem material para vedar a água";
                cleanup();
                return Result.FAILED;
            }
            signs = prep.signs();
        }
        List<ItemStack> drops = harvest && wantDrops
                ? Block.getDroppedStacks(cs, w, cur, w.getBlockEntity(cur), v, hand) : List.of();
        w.breakBlock(cur, false, v);
        MineHazards.place(w, signs);
        w.setBlockBreakingInfo(v.getId(), cur, -1);
        progress.remove(cur.asLong());
        animPos = null;
        animStage = -1;
        for (ItemStack d : drops) {
            c.receive(Tools.idOf(d), d.getCount());
        }
        if (hand.isDamageable()) {
            hand.damage(1, v, EquipmentSlot.MAINHAND);
            if (hand.isEmpty()) {
                v.equipStack(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                c.onToolBroken();
            }
        }
        c.progress();
        return cur.equals(target) ? Result.DONE : Result.RUNNING;
    }

    private Result approach(BlockPos cur, long now) {
        ServerWorld w = c.world;
        VillagerEntity v = c.v;
        c.setState(dev.villageexpansion.core.BuilderState.TRAVELING_TO_RESOURCE);
        if (stand == null || badStands.contains(stand.asLong()) || !Stand.standable(w, stand)) {
            stand = Stand.find(w, v, cur, ModConfig.mineReach, false, true, badStands, 3);
            approachSince = now;
            if (stand == null) {
                failReason = "sem posição de aproximação";
                cleanup();
                return Result.FAILED;
            }
        }
        c.nav.go(stand, 1.3, now);
        boolean timedOut = now - approachSince > ModConfig.navTimeoutTicks;
        boolean arrivedButNoReach = c.nav.arrived(v) && now - approachSince > 20;
        if (timedOut || arrivedButNoReach) {
            // procura outro lado do mesmo bloco antes de abandonar o alvo
            badStands.add(stand.asLong());
            stand = null;
            approachFails++;
            if (approachFails >= 3) {
                failReason = "rota bloqueada";
                cleanup();
                return Result.FAILED;
            }
        }
        return Result.RUNNING;
    }
}
