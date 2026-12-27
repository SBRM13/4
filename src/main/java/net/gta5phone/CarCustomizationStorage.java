package net.gta5phone;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * World-level PersistentState storing:
 * 1) Each player's saved full Los Santos Customs car customization (FullCarTuning)
 * 2) All spawned Los Santos Customs garage instances (doorCenter, facing direction)
 */
public class CarCustomizationStorage extends PersistentState {
    private static final String DATA_NAME = "gta5phone_lsc_data";

    public record GarageData(String dimensionId, BlockPos doorCenter, int dirX, int dirZ) {
        /** Unit vector pointing INTO the garage from the door. */
        public BlockPos insideSpot(int depth) {
            return doorCenter.add(dirX * depth, 0, dirZ * depth);
        }

        /** Unit vector pointing OUTSIDE the garage from the door. */
        public BlockPos outsideSpot(int dist) {
            return doorCenter.add(-dirX * dist, 0, -dirZ * dist);
        }

        public float insideYaw() {
            return (float) Math.toDegrees(Math.atan2(-dirX, dirZ));
        }

        public float outsideYaw() {
            return (float) Math.toDegrees(Math.atan2(dirX, -dirZ));
        }

        public int rightX() {
            return -dirZ;
        }

        public int rightZ() {
            return dirX;
        }
    }

    private final Map<UUID, FullCarTuning> savedTuning = new HashMap<>();
    private final List<GarageData> garages = new ArrayList<>();

    public CarCustomizationStorage() {
    }

    public static Type<CarCustomizationStorage> getPersistentStateType() {
        return new Type<>(
                CarCustomizationStorage::new,
                CarCustomizationStorage::fromNbt,
                null
        );
    }

    public static CarCustomizationStorage get(MinecraftServer server) {
        if (server == null) {
            return new CarCustomizationStorage();
        }
        ServerWorld overworld = server.getWorld(World.OVERWORLD);
        if (overworld == null) {
            overworld = server.getOverworld();
        }
        return overworld.getPersistentStateManager().getOrCreate(getPersistentStateType(), DATA_NAME);
    }

    public static CarCustomizationStorage fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        CarCustomizationStorage storage = new CarCustomizationStorage();
        if (nbt.contains("SavedConfigs", NbtElement.LIST_TYPE)) {
            NbtList list = nbt.getList("SavedConfigs", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < list.size(); i++) {
                NbtCompound c = list.getCompound(i);
                if (c.containsUuid("Uuid")) {
                    UUID uuid = c.getUuid("Uuid");
                    storage.savedTuning.put(uuid, FullCarTuning.readNbt(c));
                }
            }
        }
        if (nbt.contains("Garages", NbtElement.LIST_TYPE)) {
            NbtList list = nbt.getList("Garages", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < list.size(); i++) {
                NbtCompound g = list.getCompound(i);
                String dim = g.getString("Dim");
                int x = g.getInt("X");
                int y = g.getInt("Y");
                int z = g.getInt("Z");
                int dx = g.getInt("DirX");
                int dz = g.getInt("DirZ");
                if (dx == 0 && dz == 0) {
                    dz = 1;
                }
                storage.garages.add(new GarageData(dim, new BlockPos(x, y, z), dx, dz));
            }
        }
        return storage;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        NbtList cfgList = new NbtList();
        for (Map.Entry<UUID, FullCarTuning> entry : savedTuning.entrySet()) {
            FullCarTuning cfg = entry.getValue().normalized();
            NbtCompound c = new NbtCompound();
            c.putUuid("Uuid", entry.getKey());
            cfg.writeNbt(c);
            cfgList.add(c);
        }
        nbt.put("SavedConfigs", cfgList);

        NbtList garList = new NbtList();
        for (GarageData g : garages) {
            NbtCompound c = new NbtCompound();
            c.putString("Dim", g.dimensionId());
            c.putInt("X", g.doorCenter().getX());
            c.putInt("Y", g.doorCenter().getY());
            c.putInt("Z", g.doorCenter().getZ());
            c.putInt("DirX", g.dirX());
            c.putInt("DirZ", g.dirZ());
            garList.add(c);
        }
        nbt.put("Garages", garList);
        return nbt;
    }

    public FullCarTuning getFullTuning(UUID uuid) {
        if (uuid != null && savedTuning.containsKey(uuid)) {
            return savedTuning.get(uuid).normalized();
        }
        RaceTrackManager.CarConfig base = RaceTrackManager.getPlayerCarConfig(uuid);
        return new FullCarTuning(
                base.primaryColor(), base.secondaryColor(), base.emblemId(),
                0, 7, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                "PANTO", 7, 0
        ).normalized();
    }

    public RaceTrackManager.CarConfig getConfig(UUID uuid) {
        return getFullTuning(uuid).toBaseConfig();
    }

    public void setFullTuning(UUID uuid, FullCarTuning tuning) {
        if (uuid == null || tuning == null) {
            return;
        }
        FullCarTuning safe = tuning.normalized();
        savedTuning.put(uuid, safe);
        RaceTrackManager.setPlayerCarConfig(uuid, safe.primaryColor(), safe.secondaryColor(), safe.emblemId());
        markDirty();
    }

    public void setConfig(UUID uuid, RaceTrackManager.CarConfig config) {
        if (uuid == null || config == null) {
            return;
        }
        FullCarTuning prev = getFullTuning(uuid);
        FullCarTuning merged = new FullCarTuning(
                config.primaryColor(), config.secondaryColor(), config.emblemId(),
                prev.rimModel(), prev.rimColor(), prev.tires(),
                prev.spoiler(), prev.frontBumper(), prev.rearBumper(), prev.skirts(), prev.tint(), prev.horn(),
                prev.engine(), prev.brakes(), prev.transmission(), prev.turbo(), prev.suspension(), prev.nitro(), prev.drag(),
                prev.plateText(), prev.plateBgColor(), prev.plateTextColor()
        ).normalized();
        setFullTuning(uuid, merged);
    }

    public List<GarageData> getGarages() {
        return garages;
    }

    public void addGarage(GarageData garage) {
        if (garage == null) {
            return;
        }
        garages.removeIf(g -> g.dimensionId().equals(garage.dimensionId())
                && g.doorCenter().isWithinDistance(garage.doorCenter(), 8.0));
        garages.add(garage);
        markDirty();
    }
}
