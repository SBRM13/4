package net.gta5phone;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.enums.SlabType;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server-authoritative Los Santos Customs garage system:
 * - Commands /lsc and /garage build the GTA 5 LSC building FLUSH with the ground (-1 block offset)
 * - Light weathered brick/stone facade, dark-blue horizontal stripe, side white door, corrugated canopy,
 *   yellow bollards, tire stack, diagonal yellow asphalt stripes, workshop interior & hydraulic lift
 * - Smooth animated roll-up door (BARRIER collision on server + silky 60fps lsc_door.png on client)
 * - Full Benefactor-Panto-3.5.0 tuning saved in PersistentState and applied everywhere
 */
public final class GarageManager {
    private static final int HALF_WIDTH_RIGHT = 6;  // right side of doorway
    private static final int HALF_WIDTH_LEFT = 10;  // extended left wing for white door, signs & tire stack
    private static final int DEPTH = 14;            // total depth = 15 blocks (0..14)
    private static final int HEIGHT = 7;            // roof at y + 7
    private static final int DOOR_HALF_W = 2;       // 5-block wide opening (-2..+2)
    private static final int DOOR_H = 4;            // 4-block high opening (y+1..y+4)
    private static final int SPOT_DEPTH = 7;        // tuning spot inside the garage

    private static final int ENTER_TICKS = 42;      // ~2.1s smooth drive-in
    private static final int EXIT_TICKS = 42;       // ~2.1s smooth drive-out

    private enum SessionPhase {
        ENTERING,
        TUNING,
        EXITING
    }

    private static final class GarageSession {
        final UUID playerId;
        final UUID carId;
        final CarCustomizationStorage.GarageData garage;
        final ServerWorld world;
        final FullCarTuning originalTuning;
        FullCarTuning currentTuning;
        SessionPhase phase;
        int tick;
        Vec3d startPos;
        Vec3d targetPos;
        float carYaw;

        GarageSession(UUID playerId, UUID carId, CarCustomizationStorage.GarageData garage, ServerWorld world,
                      FullCarTuning originalTuning, Vec3d startPos, Vec3d targetPos, float carYaw) {
            this.playerId = playerId;
            this.carId = carId;
            this.garage = garage;
            this.world = world;
            this.originalTuning = originalTuning;
            this.currentTuning = originalTuning;
            this.phase = SessionPhase.ENTERING;
            this.tick = 0;
            this.startPos = startPos;
            this.targetPos = targetPos;
            this.carYaw = carYaw;
        }
    }

    private static final Map<String, Float> DOOR_OPEN_TARGET = new HashMap<>();
    private static final Map<String, Boolean> DOOR_COLLISION_OPEN = new HashMap<>();
    private static final Map<UUID, GarageSession> ACTIVE_SESSIONS = new HashMap<>();
    private static final Map<UUID, Integer> REENTER_COOLDOWN = new HashMap<>();
    private static int syncCooldownTicks = 0;

    private GarageManager() {
    }

    public static void register() {
        GarageNetwork.registerPayloads();

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(CommandManager.literal("lsc")
                    .executes(ctx -> {
                        ServerPlayerEntity player = ctx.getSource().getPlayer();
                        if (player != null) {
                            spawnGarageInFrontOf(player);
                        }
                        return 1;
                    }));
            dispatcher.register(CommandManager.literal("garage")
                    .executes(ctx -> {
                        ServerPlayerEntity player = ctx.getSource().getPlayer();
                        if (player != null) {
                            spawnGarageInFrontOf(player);
                        }
                        return 1;
                    }));
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayerEntity player = handler.getPlayer();
            if (player != null) {
                server.execute(() -> {
                    syncSavedConfigToClient(server, player);
                    syncGaragesToPlayer(server, player);
                });
            }
        });

        // C2S: live preview update inside tuning menu
        ServerPlayNetworking.registerGlobalReceiver(GarageNetwork.GaragePreviewConfigPayload.ID, (payload, ctx) ->
                ctx.server().execute(() -> {
                    ServerPlayerEntity player = ctx.player();
                    GarageSession session = ACTIVE_SESSIONS.get(player.getUuid());
                    if (session != null && session.phase == SessionPhase.TUNING) {
                        FullCarTuning safe = payload.tuning().normalized();
                        session.currentTuning = safe;
                        Entity car = session.world.getEntity(session.carId);
                        if (car != null && !car.isRemoved()) {
                            applyFullTuningSafely(car, safe);
                        }
                    }
                }));

        // C2S: Save button pressed -> persist & drive out
        ServerPlayNetworking.registerGlobalReceiver(GarageNetwork.GarageSaveAndExitPayload.ID, (payload, ctx) ->
                ctx.server().execute(() -> {
                    ServerPlayerEntity player = ctx.player();
                    MinecraftServer server = ctx.server();
                    FullCarTuning safe = payload.tuning().normalized();

                    CarCustomizationStorage.get(server).setFullTuning(player.getUuid(), safe);
                    syncSavedConfigToClient(server, player);

                    GarageSession session = ACTIVE_SESSIONS.get(player.getUuid());
                    if (session != null) {
                        session.currentTuning = safe;
                        Entity car = session.world.getEntity(session.carId);
                        if (car != null && !car.isRemoved()) {
                            applyFullTuningSafely(car, safe);
                        }
                        beginExit(server, session, player);
                        player.sendMessage(Text.literal("§6[Los Santos Customs] §aТюнинг сохранён!"), true);
                    }
                }));

        // C2S: Cancel/Esc -> restore original tuning & drive out
        ServerPlayNetworking.registerGlobalReceiver(GarageNetwork.GarageCancelExitPayload.ID, (payload, ctx) ->
                ctx.server().execute(() -> {
                    ServerPlayerEntity player = ctx.player();
                    GarageSession session = ACTIVE_SESSIONS.get(player.getUuid());
                    if (session != null) {
                        session.currentTuning = session.originalTuning;
                        Entity car = session.world.getEntity(session.carId);
                        if (car != null && !car.isRemoved()) {
                            applyFullTuningSafely(car, session.originalTuning);
                        }
                        beginExit(ctx.server(), session, player);
                    }
                }));
    }

    public static void applyFullTuningSafely(Entity car, FullCarTuning tuning) {
        if (car == null || tuning == null) {
            return;
        }
        FullCarTuning safe = tuning.normalized();
        RaceTrackManager.applyCarConfigSafely(car, safe.toBaseConfig());

        // Apply ALL exact NBT keys from Benefactor-Panto-3.5.0-mc1.21.1.jar (pico.Pico)
        try {
            NbtCompound nbt = new NbtCompound();
            car.writeNbt(nbt);
            nbt.putInt("PantoPaint", RaceTrackManager.packPantoPaint(safe.primaryColor(), safe.secondaryColor()));
            nbt.putInt("PantoEmblem", safe.emblemId());
            nbt.putInt("PantoRims", safe.packRims());
            nbt.putInt("PantoTires", safe.tires());
            nbt.putInt("PantoKit", safe.packKit());
            nbt.putInt("PantoTrim", safe.packTrim());
            nbt.putInt("PantoHorn", safe.horn());
            nbt.putInt("PantoUpgrades", safe.packUpgrades());
            nbt.putString("PantoText", safe.plateText());
            car.readNbt(nbt);
        } catch (Throwable ignored) {
        }
    }

    public static void syncSavedConfigToClient(MinecraftServer server, ServerPlayerEntity player) {
        if (server == null || player == null) {
            return;
        }
        CarCustomizationStorage storage = CarCustomizationStorage.get(server);
        FullCarTuning full = storage.getFullTuning(player.getUuid());
        RaceTrackManager.setPlayerCarConfig(player.getUuid(), full.primaryColor(), full.secondaryColor(), full.emblemId());
        try {
            ServerPlayNetworking.send(player, new GarageNetwork.SyncSavedCarConfigPayload(full));
        } catch (Throwable ignored) {
        }
    }

    public static FullCarTuning getSavedFullTuning(MinecraftServer server, UUID playerId) {
        if (server != null && playerId != null) {
            return CarCustomizationStorage.get(server).getFullTuning(playerId);
        }
        return FullCarTuning.DEFAULT;
    }

    public static RaceTrackManager.CarConfig getSavedConfig(MinecraftServer server, UUID playerId) {
        return getSavedFullTuning(server, playerId).toBaseConfig();
    }

    public static boolean isProtected(ServerWorld world, BlockPos pos) {
        if (world == null || pos == null) {
            return false;
        }
        String dimId = world.getRegistryKey().getValue().toString();
        CarCustomizationStorage storage = CarCustomizationStorage.get(world.getServer());
        for (CarCustomizationStorage.GarageData g : storage.getGarages()) {
            if (!g.dimensionId().equals(dimId)) {
                continue;
            }
            int relX = pos.getX() - g.doorCenter().getX();
            int relZ = pos.getZ() - g.doorCenter().getZ();
            int depth = relX * g.dirX() + relZ * g.dirZ();
            int side = relX * g.rightX() + relZ * g.rightZ();
            int dy = pos.getY() - g.doorCenter().getY();
            if (depth >= -1 && depth <= DEPTH && side >= -HALF_WIDTH_LEFT && side <= HALF_WIDTH_RIGHT && dy >= 0 && dy <= HEIGHT + 2) {
                return true;
            }
        }
        return false;
    }

    public static boolean isPlayerInGarage(UUID playerId) {
        return playerId != null && ACTIVE_SESSIONS.containsKey(playerId);
    }

    public static boolean isCarEntity(Entity entity) {
        if (entity == null) {
            return false;
        }
        String id = Registries.ENTITY_TYPE.getId(entity.getType()).toString();
        return id.equals("benefactor:panto") || id.equals("pico:duo");
    }

    public static void spawnGarageInFrontOf(ServerPlayerEntity player) {
        ServerWorld world = player.getServerWorld();
        Direction facing = player.getHorizontalFacing();
        int dirX = facing.getOffsetX();
        int dirZ = facing.getOffsetZ();

        // Lowered by -1 block so the floor and asphalt apron sit FLUSH with the grass/ground!
        BlockPos doorCenter = player.getBlockPos().offset(facing, 9).down();
        String dimId = world.getRegistryKey().getValue().toString();
        CarCustomizationStorage.GarageData garage = new CarCustomizationStorage.GarageData(dimId, doorCenter, dirX, dirZ);

        buildGarageStructure(world, garage);
        CarCustomizationStorage.get(player.getServer()).addGarage(garage);

        String key = garageKey(garage);
        DOOR_OPEN_TARGET.put(key, 0.0f);
        DOOR_COLLISION_OPEN.put(key, false);
        setDoorCollision(world, garage, false);

        broadcastGarages(player.getServer());
        player.sendMessage(Text.literal("§6[Los Santos Customs] §fГараж построен вровень с землёй! Подъедьте к воротам на машине."), false);
        world.playSound(null, doorCenter, SoundEvents.BLOCK_ANVIL_USE, SoundCategory.BLOCKS, 0.8f, 1.0f);
    }

    private static void buildGarageStructure(ServerWorld world, CarCustomizationStorage.GarageData g) {
        int rx = g.rightX();
        int rz = g.rightZ();
        BlockPos base = g.doorCenter();

        // Authentic weathered GTA 5 LSC palette in Minecraft pixel-art style
        BlockState wallMain = Blocks.STONE_BRICKS.getDefaultState();
        BlockState wallAlt = Blocks.CRACKED_STONE_BRICKS.getDefaultState();
        BlockState wallLight = Blocks.SMOOTH_STONE.getDefaultState();
        BlockState wallTrim = Blocks.POLISHED_ANDESITE.getDefaultState();
        BlockState stripeBlue = Blocks.BLUE_TERRACOTTA.getDefaultState();
        BlockState darkTrim = Blocks.POLISHED_DEEPSLATE.getDefaultState();
        BlockState asphalt = Blocks.GRAY_CONCRETE.getDefaultState();
        BlockState asphaltDark = Blocks.BLACK_CONCRETE.getDefaultState();
        BlockState yellow = Blocks.YELLOW_CONCRETE.getDefaultState();
        BlockState whiteDoor = Blocks.QUARTZ_BLOCK.getDefaultState();
        BlockState canopySlab = Blocks.DEEPSLATE_TILE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP);
        BlockState lamp = Blocks.SEA_LANTERN.getDefaultState();
        BlockState endRod = Blocks.OCHRE_FROGLIGHT.getDefaultState();
        BlockState glass = Blocks.LIGHT_BLUE_STAINED_GLASS.getDefaultState();
        BlockState floorMain = Blocks.POLISHED_ANDESITE.getDefaultState();
        BlockState floorAlt = Blocks.SMOOTH_STONE.getDefaultState();
        BlockState air = Blocks.AIR.getDefaultState();

        // Floor (y+0) flush with ground + cleared interior/apron
        for (int d = -6; d <= DEPTH; d++) {
            for (int s = -HALF_WIDTH_LEFT; s <= HALF_WIDTH_RIGHT; s++) {
                BlockPos below = base.add(g.dirX() * d + rx * s, -1, g.dirZ() * d + rz * s);
                world.setBlockState(below, darkTrim);

                BlockPos fl = base.add(g.dirX() * d + rx * s, 0, g.dirZ() * d + rz * s);
                if (d < 0) {
                    // Asphalt driveway with diagonal yellow NO-PARKING hatching on left side
                    boolean isHatch = (s <= -3 && ((d + s) % 3 == 0));
                    boolean isCenter = (s == 0 && Math.abs(d) % 2 == 1);
                    if (isHatch || isCenter) {
                        world.setBlockState(fl, yellow);
                    } else {
                        world.setBlockState(fl, ((d * 3 + s * 5) & 3) == 0 ? asphaltDark : asphalt);
                    }
                } else {
                    boolean checker = ((d + s) & 1) == 0;
                    boolean bayOutline = (d >= SPOT_DEPTH - 2 && d <= SPOT_DEPTH + 2 && Math.abs(s) == 2)
                            || (Math.abs(d - SPOT_DEPTH) == 2 && Math.abs(s) <= 2);
                    if (d == 1 && Math.abs(s) <= DOOR_HALF_W) {
                        world.setBlockState(fl, ((s & 1) == 0) ? yellow : asphaltDark);
                    } else if (bayOutline) {
                        world.setBlockState(fl, yellow);
                    } else {
                        world.setBlockState(fl, checker ? floorMain : floorAlt);
                    }
                }

                for (int y = 1; y <= HEIGHT + 3; y++) {
                    world.setBlockState(base.add(g.dirX() * d + rx * s, y, g.dirZ() * d + rz * s), air);
                }
            }
        }

        // Walls & roof
        for (int d = 0; d <= DEPTH; d++) {
            for (int s = -HALF_WIDTH_LEFT; s <= HALF_WIDTH_RIGHT; s++) {
                boolean isFront = (d == 0);
                boolean isBack = (d == DEPTH);
                boolean isLeft = (s == -HALF_WIDTH_LEFT);
                boolean isRight = (s == HALF_WIDTH_RIGHT);
                boolean isSide = isLeft || isRight;
                boolean isCorner = (isFront || isBack) && isSide;

                for (int y = 1; y <= HEIGHT - 1; y++) {
                    BlockPos p = base.add(g.dirX() * d + rx * s, y, g.dirZ() * d + rz * s);

                    if (isCorner) {
                        world.setBlockState(p, (y == 5) ? stripeBlue : wallTrim);
                    } else if (isFront) {
                        if (Math.abs(s) <= DOOR_HALF_W && y <= DOOR_H) {
                            world.setBlockState(p, air); // roll-up door opening
                        } else if (s == -5 && (y == 1 || y == 2)) {
                            // Classic white personnel side door
                            world.setBlockState(p, whiteDoor);
                        } else if (y == 5) {
                            // Iconic dark-blue horizontal stripe across facade
                            world.setBlockState(p, stripeBlue);
                        } else if (y == 1) {
                            world.setBlockState(p, wallTrim);
                        } else {
                            world.setBlockState(p, ((s + y * 3) & 3) == 0 ? wallAlt : wallMain);
                        }
                    } else if (isBack) {
                        if (y == 5) {
                            world.setBlockState(p, stripeBlue);
                        } else if (y == 3 && Math.abs(s) <= 2) {
                            world.setBlockState(p, glass);
                        } else if (y == 1) {
                            world.setBlockState(p, wallTrim);
                        } else {
                            world.setBlockState(p, ((s + y) & 3) == 0 ? wallAlt : wallMain);
                        }
                    } else if (isSide) {
                        if (y == 5) {
                            world.setBlockState(p, stripeBlue);
                        } else if (y >= 2 && y <= 4 && d >= 4 && d <= DEPTH - 4 && d != 7) {
                            world.setBlockState(p, glass);
                        } else if (y == 1) {
                            world.setBlockState(p, wallTrim);
                        } else {
                            world.setBlockState(p, ((d + y) & 3) == 0 ? wallAlt : wallMain);
                        }
                    }
                }

                // Slightly higher front parapet wall behind the big round LSC logo
                if (isFront && s >= -DOOR_HALF_W - 2 && s <= DOOR_HALF_W + 2) {
                    world.setBlockState(base.add(rx * s, HEIGHT, rz * s), wallLight);
                    world.setBlockState(base.add(rx * s, HEIGHT + 1, rz * s), wallLight);
                    world.setBlockState(base.add(rx * s, HEIGHT + 2, rz * s), darkTrim);
                }

                // Roof
                BlockPos roof = base.add(g.dirX() * d + rx * s, HEIGHT, g.dirZ() * d + rz * s);
                boolean isLamp = (d == 4 || d == 7 || d == 10) && (s == -3 || s == 0 || s == 3);
                if (isLamp) {
                    world.setBlockState(roof, lamp);
                } else if (isFront || isBack || isSide) {
                    world.setBlockState(roof, darkTrim);
                } else {
                    world.setBlockState(roof, wallTrim);
                }
            }
        }

        // Corrugated metal canopy above the roll-up door + warm lamp underneath
        for (int s = -DOOR_HALF_W - 1; s <= DOOR_HALF_W + 1; s++) {
            BlockPos c1 = base.add(-g.dirX() + rx * s, DOOR_H + 1, -g.dirZ() + rz * s);
            BlockPos c2 = base.add(-g.dirX() * 2 + rx * s, DOOR_H + 1, -g.dirZ() * 2 + rz * s);
            world.setBlockState(c1, canopySlab);
            world.setBlockState(c2, canopySlab);
        }
        // Lamp under canopy
        world.setBlockState(base.add(-g.dirX(), DOOR_H, -g.dirZ()), endRod);
        // Canopy side brackets
        world.setBlockState(base.add(-g.dirX() + rx * (-DOOR_HALF_W - 1), DOOR_H, -g.dirZ() + rz * (-DOOR_HALF_W - 1)), Blocks.IRON_BARS.getDefaultState());
        world.setBlockState(base.add(-g.dirX() + rx * (DOOR_HALF_W + 1), DOOR_H, -g.dirZ() + rz * (DOOR_HALF_W + 1)), Blocks.IRON_BARS.getDefaultState());

        // Raised yellow-edged sidewalk left of garage door (like image_db7b22.jpg)
        for (int s = -HALF_WIDTH_LEFT + 1; s <= -DOOR_HALF_W - 1; s++) {
            BlockPos curb = base.add(-g.dirX() + rx * s, 0, -g.dirZ() + rz * s);
            world.setBlockState(curb, wallLight);
        }

        // Yellow safety bollards flanking the driveway
        for (int side : new int[]{-DOOR_HALF_W - 1, DOOR_HALF_W + 1}) {
            BlockPos bollard = base.add(-g.dirX() * 2 + rx * side, 1, -g.dirZ() * 2 + rz * side);
            world.setBlockState(bollard, yellow);
        }

        // Spare tire stack on the far left exterior (like image_db7b22.jpg)
        world.setBlockState(base.add(-g.dirX() + rx * (-HALF_WIDTH_LEFT + 2), 1, -g.dirZ() + rz * (-HALF_WIDTH_LEFT + 2)), asphaltDark);
        world.setBlockState(base.add(-g.dirX() + rx * (-HALF_WIDTH_LEFT + 2), 2, -g.dirZ() + rz * (-HALF_WIDTH_LEFT + 2)), asphaltDark);
        world.setBlockState(base.add(-g.dirX() + rx * (-HALF_WIDTH_LEFT + 3), 1, -g.dirZ() + rz * (-HALF_WIDTH_LEFT + 3)), asphaltDark);

        // Interior workshop details
        setRel(world, g, 5, -HALF_WIDTH_LEFT + 1, 1, Blocks.CRAFTING_TABLE.getDefaultState());
        setRel(world, g, 6, -HALF_WIDTH_LEFT + 1, 1, Blocks.ANVIL.getDefaultState());
        setRel(world, g, 7, -HALF_WIDTH_LEFT + 1, 1, Blocks.FURNACE.getDefaultState());
        setRel(world, g, 8, -HALF_WIDTH_LEFT + 1, 1, Blocks.SMITHING_TABLE.getDefaultState());
        setRel(world, g, 9, -HALF_WIDTH_LEFT + 1, 1, Blocks.BARREL.getDefaultState());

        setRel(world, g, 5, HALF_WIDTH_RIGHT - 1, 1, asphaltDark);
        setRel(world, g, 6, HALF_WIDTH_RIGHT - 1, 1, asphaltDark);
        setRel(world, g, 8, HALF_WIDTH_RIGHT - 1, 1, Blocks.GRINDSTONE.getDefaultState());
        setRel(world, g, 9, HALF_WIDTH_RIGHT - 1, 1, Blocks.CHEST.getDefaultState());
        setRel(world, g, 10, HALF_WIDTH_RIGHT - 1, 1, Blocks.BARREL.getDefaultState());

        // Hydraulic lift near back wall
        BlockState iron = Blocks.IRON_BLOCK.getDefaultState();
        BlockState slab = Blocks.STONE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM);
        for (int s : new int[]{-3, 3}) {
            setRel(world, g, DEPTH - 2, s, 1, iron);
            setRel(world, g, DEPTH - 2, s, 2, iron);
            setRel(world, g, DEPTH - 2, s, 3, iron);
        }
        for (int s = -2; s <= 2; s++) {
            setRel(world, g, DEPTH - 2, s, 1, slab);
        }
    }

    private static void setRel(ServerWorld world, CarCustomizationStorage.GarageData g, int depth, int side, int y, BlockState state) {
        BlockPos p = g.doorCenter().add(g.dirX() * depth + g.rightX() * side, y, g.dirZ() * depth + g.rightZ() * side);
        world.setBlockState(p, state);
    }

    private static String garageKey(CarCustomizationStorage.GarageData g) {
        return g.dimensionId() + "@" + g.doorCenter().getX() + "," + g.doorCenter().getY() + "," + g.doorCenter().getZ();
    }

    /** Invisible barrier blocks handle solid collision while client renders silky smooth lsc_door.png. */
    private static void setDoorCollision(ServerWorld world, CarCustomizationStorage.GarageData g, boolean open) {
        int rx = g.rightX();
        int rz = g.rightZ();
        BlockState state = open ? Blocks.AIR.getDefaultState() : Blocks.BARRIER.getDefaultState();
        for (int y = 1; y <= DOOR_H; y++) {
            for (int s = -DOOR_HALF_W; s <= DOOR_HALF_W; s++) {
                BlockPos p = g.doorCenter().add(rx * s, y, rz * s);
                if (world.getBlockState(p).getBlock() != state.getBlock()) {
                    world.setBlockState(p, state, Block.NOTIFY_ALL);
                }
            }
        }
    }

    private static void syncGaragesToPlayer(MinecraftServer server, ServerPlayerEntity player) {
        if (server == null || player == null) {
            return;
        }
        List<GarageNetwork.GarageVisualEntry> entries = buildVisualEntries(server);
        try {
            ServerPlayNetworking.send(player, new GarageNetwork.SyncGaragesS2CPayload(entries));
        } catch (Throwable ignored) {
        }
    }

    private static void broadcastGarages(MinecraftServer server) {
        if (server == null) {
            return;
        }
        List<GarageNetwork.GarageVisualEntry> entries = buildVisualEntries(server);
        GarageNetwork.SyncGaragesS2CPayload payload = new GarageNetwork.SyncGaragesS2CPayload(entries);
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            try {
                ServerPlayNetworking.send(p, payload);
            } catch (Throwable ignored) {
            }
        }
    }

    private static List<GarageNetwork.GarageVisualEntry> buildVisualEntries(MinecraftServer server) {
        List<GarageNetwork.GarageVisualEntry> entries = new ArrayList<>();
        for (CarCustomizationStorage.GarageData g : CarCustomizationStorage.get(server).getGarages()) {
            float target = DOOR_OPEN_TARGET.getOrDefault(garageKey(g), 0.0f);
            entries.add(new GarageNetwork.GarageVisualEntry(
                    g.doorCenter().getX(), g.doorCenter().getY(), g.doorCenter().getZ(),
                    g.dirX(), g.dirZ(), target
            ));
        }
        return entries;
    }

    public static void tickServer(MinecraftServer server) {
        if (server == null) {
            return;
        }

        Iterator<Map.Entry<UUID, Integer>> cdIt = REENTER_COOLDOWN.entrySet().iterator();
        while (cdIt.hasNext()) {
            Map.Entry<UUID, Integer> e = cdIt.next();
            int next = e.getValue() - 1;
            if (next <= 0) {
                cdIt.remove();
            } else {
                e.setValue(next);
            }
        }

        Iterator<Map.Entry<UUID, GarageSession>> it = ACTIVE_SESSIONS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, GarageSession> entry = it.next();
            GarageSession s = entry.getValue();
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(s.playerId);
            Entity car = s.world.getEntity(s.carId);
            if (player == null || car == null || car.isRemoved()) {
                if (player != null) {
                    sendState(player, 0, s);
                }
                it.remove();
                continue;
            }

            if (!player.hasVehicle() || player.getVehicle() != car) {
                player.startRiding(car, true);
            }
            car.setVelocity(Vec3d.ZERO);

            if (s.phase == SessionPhase.ENTERING) {
                s.tick++;
                float t = Math.min(1.0f, s.tick / (float) ENTER_TICKS);
                float eased = easeInOutCubic(t);
                Vec3d pos = lerpVec(s.startPos, s.targetPos, eased);
                car.refreshPositionAndAngles(pos.x, pos.y, pos.z, s.carYaw, 0.0f);
                car.velocityModified = true;

                if (s.tick >= ENTER_TICKS) {
                    s.phase = SessionPhase.TUNING;
                    s.tick = 0;
                    sendState(player, 2, s);
                    s.world.playSound(null, s.garage.doorCenter(), SoundEvents.BLOCK_PISTON_CONTRACT, SoundCategory.BLOCKS, 0.8f, 0.85f);
                }
            } else if (s.phase == SessionPhase.TUNING) {
                car.refreshPositionAndAngles(s.targetPos.x, s.targetPos.y, s.targetPos.z, s.carYaw, 0.0f);
            } else if (s.phase == SessionPhase.EXITING) {
                s.tick++;
                float t = Math.min(1.0f, s.tick / (float) EXIT_TICKS);
                float eased = easeInOutCubic(t);
                Vec3d pos = lerpVec(s.startPos, s.targetPos, eased);
                car.refreshPositionAndAngles(pos.x, pos.y, pos.z, s.carYaw, 0.0f);
                car.velocityModified = true;

                if (s.tick >= EXIT_TICKS) {
                    sendState(player, 0, s);
                    REENTER_COOLDOWN.put(s.playerId, 75);
                    it.remove();
                }
            }
        }

        CarCustomizationStorage storage = CarCustomizationStorage.get(server);
        List<CarCustomizationStorage.GarageData> garages = storage.getGarages();
        if (garages.isEmpty()) {
            return;
        }

        boolean doorChanged = false;
        for (CarCustomizationStorage.GarageData g : garages) {
            ServerWorld world = findWorld(server, g.dimensionId());
            if (world == null || !world.isChunkLoaded(g.doorCenter())) {
                continue;
            }

            boolean shouldOpen = false;
            boolean sessionClosingDoor = false;
            for (GarageSession s : ACTIVE_SESSIONS.values()) {
                if (s.garage.equals(g)) {
                    if (s.phase == SessionPhase.TUNING) {
                        sessionClosingDoor = true;
                    } else {
                        shouldOpen = true;
                    }
                }
            }

            if (!sessionClosingDoor) {
                Box detectBox = new Box(g.doorCenter()).expand(9.0, 3.5, 9.0);
                List<Entity> nearby = world.getOtherEntities(null, detectBox, GarageManager::isCarEntity);
                for (Entity car : nearby) {
                    if (car.getFirstPassenger() instanceof ServerPlayerEntity player) {
                        shouldOpen = true;
                        if (!ACTIVE_SESSIONS.containsKey(player.getUuid())
                                && !REENTER_COOLDOWN.containsKey(player.getUuid())
                                && !ServerRaceManager.isInActiveRace(player.getUuid())) {
                            double relX = car.getX() - (g.doorCenter().getX() + 0.5);
                            double relZ = car.getZ() - (g.doorCenter().getZ() + 0.5);
                            double forwardDist = relX * g.dirX() + relZ * g.dirZ();
                            double sideDist = Math.abs(relX * g.rightX() + relZ * g.rightZ());
                            if (forwardDist >= -3.8 && forwardDist <= 2.2 && sideDist <= 2.8) {
                                beginEnter(server, world, g, player, car);
                                shouldOpen = true;
                                doorChanged = true;
                            }
                        }
                    }
                }
            }

            String key = garageKey(g);
            float prevTarget = DOOR_OPEN_TARGET.getOrDefault(key, 0.0f);
            float nextTarget = shouldOpen ? 1.0f : 0.0f;
            if (Math.abs(prevTarget - nextTarget) > 0.01f) {
                DOOR_OPEN_TARGET.put(key, nextTarget);
                doorChanged = true;
                world.playSound(null, g.doorCenter(),
                        shouldOpen ? SoundEvents.BLOCK_PISTON_EXTEND : SoundEvents.BLOCK_PISTON_CONTRACT,
                        SoundCategory.BLOCKS, 0.7f, shouldOpen ? 1.05f : 0.85f);
            }
            boolean prevCol = DOOR_COLLISION_OPEN.getOrDefault(key, false);
            if (prevCol != shouldOpen) {
                DOOR_COLLISION_OPEN.put(key, shouldOpen);
                setDoorCollision(world, g, shouldOpen);
            }
        }

        syncCooldownTicks++;
        if (doorChanged || syncCooldownTicks >= 40) {
            syncCooldownTicks = 0;
            broadcastGarages(server);
        }
    }

    private static void beginEnter(MinecraftServer server, ServerWorld world, CarCustomizationStorage.GarageData g,
                                   ServerPlayerEntity player, Entity car) {
        FullCarTuning saved = CarCustomizationStorage.get(server).getFullTuning(player.getUuid());
        applyFullTuningSafely(car, saved);

        BlockPos spotBlock = g.insideSpot(SPOT_DEPTH);
        Vec3d spotPos = new Vec3d(spotBlock.getX() + 0.5, g.doorCenter().getY() + 1.05, spotBlock.getZ() + 0.5);
        Vec3d startPos = car.getPos();
        float yaw = g.insideYaw();

        GarageSession session = new GarageSession(player.getUuid(), car.getUuid(), g, world, saved, startPos, spotPos, yaw);
        ACTIVE_SESSIONS.put(player.getUuid(), session);

        String key = garageKey(g);
        DOOR_OPEN_TARGET.put(key, 1.0f);
        DOOR_COLLISION_OPEN.put(key, true);
        setDoorCollision(world, g, true);

        world.playSound(null, g.doorCenter(), SoundEvents.BLOCK_IRON_DOOR_OPEN, SoundCategory.BLOCKS, 0.9f, 0.9f);
        sendState(player, 1, session);
    }

    private static void beginExit(MinecraftServer server, GarageSession session, ServerPlayerEntity player) {
        session.phase = SessionPhase.EXITING;
        session.tick = 0;
        session.startPos = session.targetPos;
        BlockPos outBlock = session.garage.outsideSpot(6);
        session.targetPos = new Vec3d(outBlock.getX() + 0.5, session.garage.doorCenter().getY() + 1.05, outBlock.getZ() + 0.5);
        session.carYaw = session.garage.outsideYaw();

        String key = garageKey(session.garage);
        DOOR_OPEN_TARGET.put(key, 1.0f);
        DOOR_COLLISION_OPEN.put(key, true);
        setDoorCollision(session.world, session.garage, true);
        broadcastGarages(server);

        session.world.playSound(null, session.garage.doorCenter(), SoundEvents.BLOCK_PISTON_EXTEND, SoundCategory.BLOCKS, 0.9f, 1.05f);
        sendState(player, 3, session);
    }

    private static void sendState(ServerPlayerEntity player, int phase, GarageSession s) {
        BlockPos spot = s.garage.insideSpot(SPOT_DEPTH);
        try {
            ServerPlayNetworking.send(player, new GarageNetwork.GarageStatePayload(
                    phase,
                    spot.getX() + 0.5, s.garage.doorCenter().getY() + 1.05, spot.getZ() + 0.5,
                    s.garage.insideYaw(),
                    s.garage.dirX(), s.garage.dirZ(),
                    s.currentTuning
            ));
        } catch (Throwable ignored) {
        }
    }

    private static ServerWorld findWorld(MinecraftServer server, String dimId) {
        for (ServerWorld sw : server.getWorlds()) {
            if (sw.getRegistryKey().getValue().toString().equals(dimId)) {
                return sw;
            }
        }
        return null;
    }

    private static float easeInOutCubic(float t) {
        return t < 0.5f ? 4.0f * t * t * t : 1.0f - (float) Math.pow(-2.0f * t + 2.0f, 3) / 2.0f;
    }

    private static Vec3d lerpVec(Vec3d a, Vec3d b, float t) {
        return new Vec3d(
                a.x + (b.x - a.x) * t,
                a.y + (b.y - a.y) * t,
                a.z + (b.z - a.z) * t
        );
    }
}
