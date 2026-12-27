package net.gta5phone;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * C2S and S2C CustomPayload definitions for Los Santos Customs:
 * full Benefactor-Panto tuning sync, garage animation state, and smooth 3D garage door/facade rendering.
 */
public final class GarageNetwork {
    private static boolean registered = false;

    private GarageNetwork() {
    }

    public static void registerPayloads() {
        if (registered) {
            return;
        }
        registered = true;

        // C2S
        PayloadTypeRegistry.playC2S().register(GaragePreviewConfigPayload.ID, GaragePreviewConfigPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(GarageSaveAndExitPayload.ID, GarageSaveAndExitPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(GarageCancelExitPayload.ID, GarageCancelExitPayload.CODEC);

        // S2C
        PayloadTypeRegistry.playS2C().register(SyncSavedCarConfigPayload.ID, SyncSavedCarConfigPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(GarageStatePayload.ID, GarageStatePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SyncGaragesS2CPayload.ID, SyncGaragesS2CPayload.CODEC);
    }

    public record GarageVisualEntry(int x, int y, int z, int dirX, int dirZ, float doorOpenTarget) {
    }

    // ==================== C2S PAYLOADS ====================

    public record GaragePreviewConfigPayload(FullCarTuning tuning) implements CustomPayload {
        public static final Id<GaragePreviewConfigPayload> ID =
                new Id<>(Identifier.of(Gta5PhoneMod.MOD_ID, "lsc_preview_config"));
        public static final PacketCodec<RegistryByteBuf, GaragePreviewConfigPayload> CODEC = PacketCodec.of(
                (v, buf) -> v.tuning().writeBuf(buf),
                buf -> new GaragePreviewConfigPayload(FullCarTuning.readBuf(buf))
        );

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    public record GarageSaveAndExitPayload(FullCarTuning tuning) implements CustomPayload {
        public static final Id<GarageSaveAndExitPayload> ID =
                new Id<>(Identifier.of(Gta5PhoneMod.MOD_ID, "lsc_save_exit"));
        public static final PacketCodec<RegistryByteBuf, GarageSaveAndExitPayload> CODEC = PacketCodec.of(
                (v, buf) -> v.tuning().writeBuf(buf),
                buf -> new GarageSaveAndExitPayload(FullCarTuning.readBuf(buf))
        );

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    public record GarageCancelExitPayload() implements CustomPayload {
        public static final GarageCancelExitPayload INSTANCE = new GarageCancelExitPayload();
        public static final Id<GarageCancelExitPayload> ID =
                new Id<>(Identifier.of(Gta5PhoneMod.MOD_ID, "lsc_cancel_exit"));
        public static final PacketCodec<RegistryByteBuf, GarageCancelExitPayload> CODEC = PacketCodec.unit(INSTANCE);

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    // ==================== S2C PAYLOADS ====================

    public record SyncSavedCarConfigPayload(FullCarTuning tuning) implements CustomPayload {
        public static final Id<SyncSavedCarConfigPayload> ID =
                new Id<>(Identifier.of(Gta5PhoneMod.MOD_ID, "lsc_sync_saved_config"));
        public static final PacketCodec<RegistryByteBuf, SyncSavedCarConfigPayload> CODEC = PacketCodec.of(
                (v, buf) -> v.tuning().writeBuf(buf),
                buf -> new SyncSavedCarConfigPayload(FullCarTuning.readBuf(buf))
        );

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /**
     * phase: 0 = inactive/done, 1 = entering animation, 2 = tuning UI open, 3 = exiting animation
     */
    public record GarageStatePayload(
            int phase,
            double spotX, double spotY, double spotZ,
            float carYaw,
            int dirX, int dirZ,
            FullCarTuning tuning
    ) implements CustomPayload {
        public static final Id<GarageStatePayload> ID =
                new Id<>(Identifier.of(Gta5PhoneMod.MOD_ID, "lsc_state"));
        public static final PacketCodec<RegistryByteBuf, GarageStatePayload> CODEC = PacketCodec.of(
                (v, buf) -> {
                    buf.writeVarInt(v.phase());
                    buf.writeDouble(v.spotX());
                    buf.writeDouble(v.spotY());
                    buf.writeDouble(v.spotZ());
                    buf.writeFloat(v.carYaw());
                    buf.writeVarInt(v.dirX());
                    buf.writeVarInt(v.dirZ());
                    v.tuning().writeBuf(buf);
                },
                buf -> new GarageStatePayload(
                        buf.readVarInt(),
                        buf.readDouble(), buf.readDouble(), buf.readDouble(),
                        buf.readFloat(),
                        buf.readVarInt(), buf.readVarInt(),
                        FullCarTuning.readBuf(buf)
                )
        );

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    public record SyncGaragesS2CPayload(List<GarageVisualEntry> garages) implements CustomPayload {
        public static final Id<SyncGaragesS2CPayload> ID =
                new Id<>(Identifier.of(Gta5PhoneMod.MOD_ID, "lsc_sync_garages"));
        public static final PacketCodec<RegistryByteBuf, SyncGaragesS2CPayload> CODEC = PacketCodec.of(
                (v, buf) -> {
                    buf.writeVarInt(v.garages().size());
                    for (GarageVisualEntry g : v.garages()) {
                        buf.writeVarInt(g.x());
                        buf.writeVarInt(g.y());
                        buf.writeVarInt(g.z());
                        buf.writeVarInt(g.dirX());
                        buf.writeVarInt(g.dirZ());
                        buf.writeFloat(g.doorOpenTarget());
                    }
                },
                buf -> {
                    int n = buf.readVarInt();
                    List<GarageVisualEntry> list = new ArrayList<>(Math.max(0, Math.min(64, n)));
                    for (int i = 0; i < n; i++) {
                        list.add(new GarageVisualEntry(
                                buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                                buf.readVarInt(), buf.readVarInt(), buf.readFloat()
                        ));
                    }
                    return new SyncGaragesS2CPayload(list);
                }
        );

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }
}
