package dev.villageexpansion.net;

import dev.villageexpansion.block.PlanningTable;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/**
 * Conversa entre servidor e cliente. Só três coisas trafegam: o relatório da vila, as ofertas da Mesa de
 * Planejamento e a escolha do jogador. Tudo em texto simples — sem estado sincronizado, sem inventário remoto.
 */
public final class ModNet {
    private ModNet() {
    }

    public static final String MOD_ID = "villageexpansion";

    private static Identifier id(String path) {
        return Identifier.of(MOD_ID, path);
    }

    /** Relatório da vila: uma linha por obra e por construtor (ver {@code report/Report}). */
    public record ReportS2C(List<String> lines) implements CustomPayload {
        public static final CustomPayload.Id<ReportS2C> ID = new CustomPayload.Id<>(id("report"));
        public static final PacketCodec<RegistryByteBuf, ReportS2C> CODEC = PacketCodec.tuple(
                PacketCodecs.STRING.collect(PacketCodecs.toList()), ReportS2C::lines, ReportS2C::new);

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Ofertas da Mesa de Planejamento: "id|redstone|chaveDaDica|rabisco|podePagar". */
    public record PlanOptionsS2C(BlockPos table, List<String> lines) implements CustomPayload {
        public static final CustomPayload.Id<PlanOptionsS2C> ID = new CustomPayload.Id<>(id("plan_options"));
        public static final PacketCodec<RegistryByteBuf, PlanOptionsS2C> CODEC = PacketCodec.tuple(
                BlockPos.PACKET_CODEC, PlanOptionsS2C::table,
                PacketCodecs.STRING.collect(PacketCodecs.toList()), PlanOptionsS2C::lines,
                PlanOptionsS2C::new);

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Escolha do jogador na Mesa de Planejamento. */
    public record PlanPickC2S(BlockPos table, int index) implements CustomPayload {
        public static final CustomPayload.Id<PlanPickC2S> ID = new CustomPayload.Id<>(id("plan_pick"));
        public static final PacketCodec<RegistryByteBuf, PlanPickC2S> CODEC = PacketCodec.tuple(
                BlockPos.PACKET_CODEC, PlanPickC2S::table,
                PacketCodecs.VAR_INT, PlanPickC2S::index,
                PlanPickC2S::new);

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Tarefa atual do construtor, mostrada embaixo da tela de troca. */
    public record TaskHintS2C(String text) implements CustomPayload {
        public static final CustomPayload.Id<TaskHintS2C> ID = new CustomPayload.Id<>(id("task_hint"));
        public static final PacketCodec<RegistryByteBuf, TaskHintS2C> CODEC = PacketCodec.tuple(
                PacketCodecs.STRING, TaskHintS2C::text, TaskHintS2C::new);

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Registro dos tipos: precisa acontecer nos dois lados. */
    public static void registerCommon() {
        PayloadTypeRegistry.playS2C().register(ReportS2C.ID, ReportS2C.CODEC);
        PayloadTypeRegistry.playS2C().register(PlanOptionsS2C.ID, PlanOptionsS2C.CODEC);
        PayloadTypeRegistry.playS2C().register(TaskHintS2C.ID, TaskHintS2C.CODEC);
        PayloadTypeRegistry.playC2S().register(PlanPickC2S.ID, PlanPickC2S.CODEC);
    }

    public static void registerServerReceivers() {
        ServerPlayNetworking.registerGlobalReceiver(PlanPickC2S.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            player.server.execute(() -> PlanningTable.pick(player, payload.table(), payload.index()));
        });
    }

    public static void send(ServerPlayerEntity player, CustomPayload payload) {
        ServerPlayNetworking.send(player, payload);
    }
}
