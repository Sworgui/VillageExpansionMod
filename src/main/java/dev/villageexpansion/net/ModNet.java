package dev.villageexpansion.net;

import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

/**
 * Conversa entre servidor e cliente. Só duas coisas trafegam, as duas em texto simples: o relatório da vila e
 * a tarefa do construtor com quem se está negociando. A Mesa de Planejamento não passa por aqui — ela é um
 * ScreenHandler de verdade, com slots e botões.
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

    /** Tarefa atual do construtor, mostrada embaixo da tela de troca. */
    public record TaskHintS2C(String state, String detail) implements CustomPayload {
        public static final CustomPayload.Id<TaskHintS2C> ID = new CustomPayload.Id<>(id("task_hint"));
        public static final PacketCodec<RegistryByteBuf, TaskHintS2C> CODEC = PacketCodec.tuple(
                PacketCodecs.STRING, TaskHintS2C::state,
                PacketCodecs.STRING, TaskHintS2C::detail,
                TaskHintS2C::new);

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Registro dos tipos: precisa acontecer nos dois lados. */
    public static void registerCommon() {
        PayloadTypeRegistry.playS2C().register(ReportS2C.ID, ReportS2C.CODEC);
        PayloadTypeRegistry.playS2C().register(TaskHintS2C.ID, TaskHintS2C.CODEC);
    }

    /** Nada chega do cliente: a Mesa de Planejamento usa os botões do próprio ScreenHandler. */
    public static void registerServerReceivers() {
    }

    public static void send(ServerPlayerEntity player, CustomPayload payload) {
        ServerPlayNetworking.send(player, payload);
    }
}
