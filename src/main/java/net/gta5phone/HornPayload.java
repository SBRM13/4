package net.gta5phone;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * C2S packet sent when the player taps the horn key (E) inside a Benefactor Panto / Duo.
 * Server reads the vehicle's PantoHorn NBT (or owner's saved horn) and broadcasts the
 * full SoundEvent (pico:horn0..5) to every player nearby, including the driver.
 */
public record HornPayload() implements CustomPayload {
    public static final HornPayload INSTANCE = new HornPayload();
    public static final CustomPayload.Id<HornPayload> ID =
            new CustomPayload.Id<>(Identifier.of("gta5phone", "car_horn"));
    public static final PacketCodec<RegistryByteBuf, HornPayload> CODEC =
            PacketCodec.unit(INSTANCE);

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
