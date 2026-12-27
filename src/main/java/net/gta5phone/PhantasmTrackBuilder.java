package net.gta5phone;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * Track #2 ("Фантасмагория", mapIndex = 1) rebuilt directly from the Rockstar Social Club
 * route map (image_3c30aa.jpg) and video style (n_kmRaTLVks, 7:21 - 32:25):
 * - Start in Paleto Bay city (green dot) -> 5 city turns to the coast
 * - Dense central-south ocean spiral cluster (9 yellow checkpoints)
 * - Western outer arc north (5 yellow checkpoints)
 * - Upper crossing -> long NE boost arm to the far island & back (6 yellow checkpoints)
 * - Diagonal return straight to the checkered FINISH arch near the coast
 * Total: 25 yellow checkpoints + 1 FINISH = 26 waypoints.
 * Style: bright red concrete over real ocean water, white edge barriers, red lattice arch,
 * yellow/black turnaround chevron sign, lime green boost strips.
 */
public final class PhantasmTrackBuilder {
    public static final int MIN_X = -92;
    public static final int MAX_X = 86;
    public static final int MIN_Z = -127;
    public static final int MAX_Z = 117;

    private static final int START_X = 35;
    private static final int START_Z = 107;
    private static final float START_YAW = -136.4f;

    // Exact 25 yellow checkpoint circles from image_3c30aa.jpg + checkered FINISH flag
    private static final double[][] CP_COORDS = new double[][]{
            {   76, 0,   64 }, //  1: Городской поворот 1
            {   45, 0,   36 }, //  2: Северный угол города
            {   19, 0,   49 }, //  3: Средний изгиб города
            {   -4, 0,   43 }, //  4: Выезд к побережью
            {  -10, 0,   57 }, //  5: Вход в океан
            {  -27, 1,   39 }, //  6: Спираль — вход
            {  -31, 1,   37 }, //  7: Спираль — виток 1
            {  -36, 1,   33 }, //  8: Спираль — верх
            {  -38, 1,   39 }, //  9: Спираль — центр
            {  -43, 1,   40 }, // 10: Спираль — поворот
            {  -53, 1,   32 }, // 11: Спираль — запад
            {  -52, 1,   41 }, // 12: Спираль — спуск
            {  -48, 1,   47 }, // 13: Спираль — юг
            {  -32, 1,   47 }, // 14: Спираль — выход
            {  -73, 1,   59 }, // 15: Западная дуга — низ
            {  -76, 1,   46 }, // 16: Западная дуга — подъём
            {  -78, 1,   31 }, // 17: Западная дуга — середина
            {  -82, 1,    6 }, // 18: Западная дуга — верх
            {  -65, 1,    4 }, // 19: Выход к перекрёстку
            {  -45, 1,   -5 }, // 20: Перекрёсток — юг
            {  -52, 1,  -12 }, // 21: Перекрёсток — центр
            {  -47, 1,  -27 }, // 22: Выход на СВ-плечо
            {  -59, 1,  -34 }, // 23: Разгон на остров
            {   11, 1, -117 }, // 24: Дальний островок (разворот)
            {  -44, 1,  -31 }, // 25: Возврат с острова
            {  -12, 0,   35 }  // 26: ФИНИШ (у берега)
    };

    private PhantasmTrackBuilder() {
    }

    public static List<RaceTrackManager.Checkpoint> buildCheckpoints(BlockPos origin) {
        List<RaceTrackManager.Checkpoint> list = new ArrayList<>(CP_COORDS.length);
        for (int i = 0; i < CP_COORDS.length; i++) {
            double[] cur = CP_COORDS[i];
            double[] nxt = (i + 1 < CP_COORDS.length) ? CP_COORDS[i + 1] : cur;
            float yaw = (i + 1 < CP_COORDS.length)
                    ? RaceTrackManager.computeYaw(cur[0], cur[2], nxt[0], nxt[2])
                    : RaceTrackManager.computeYaw(CP_COORDS[i - 1][0], CP_COORDS[i - 1][2], cur[0], cur[2]);
            list.add(new RaceTrackManager.Checkpoint(
                    origin.getX() + cur[0],
                    origin.getY() + cur[1] + 1.0,
                    origin.getZ() + cur[2],
                    yaw
            ));
        }
        return list;
    }

    public static List<RaceTrackManager.GridSlot> buildGridSlots(BlockPos origin) {
        List<RaceTrackManager.GridSlot> slots = new ArrayList<>(16);
        double rad = Math.toRadians(START_YAW);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        double rx = -fz;
        double rz = fx;
        for (int i = 0; i < 16; i++) {
            int row = i / 2;
            int col = i % 2;
            double back = row * 3.8 + (col == 1 ? 1.2 : 0.0);
            double side = (col == 0 ? -1.8 : 1.8);
            slots.add(new RaceTrackManager.GridSlot(
                    origin.getX() + START_X - fx * back + rx * side,
                    origin.getY() + 1.0,
                    origin.getZ() + START_Z - fz * back + rz * side,
                    START_YAW
            ));
        }
        return slots;
    }

    public static boolean isProtected(BlockPos origin, BlockPos pos) {
        if (origin == null || pos == null) {
            return false;
        }
        int dx = pos.getX() - origin.getX();
        int dz = pos.getZ() - origin.getZ();
        int dy = pos.getY() - origin.getY();
        return dx >= MIN_X - 4 && dx <= MAX_X + 4
                && dz >= MIN_Z - 4 && dz <= MAX_Z + 4
                && dy >= -10 && dy <= 18;
    }

    public static void build(ServerWorld world, BlockPos origin) {
        BlockState red = Blocks.RED_CONCRETE.getDefaultState();
        BlockState darkRed = Blocks.RED_TERRACOTTA.getDefaultState();
        BlockState redGlass = Blocks.RED_STAINED_GLASS.getDefaultState();
        BlockState asphalt = Blocks.GRAY_CONCRETE.getDefaultState();
        BlockState darkAsphalt = Blocks.BLACK_CONCRETE.getDefaultState();
        BlockState white = Blocks.WHITE_CONCRETE.getDefaultState();
        BlockState yellow = Blocks.YELLOW_CONCRETE.getDefaultState();
        BlockState black = Blocks.BLACK_CONCRETE.getDefaultState();
        BlockState lime = Blocks.LIME_CONCRETE.getDefaultState();
        BlockState water = Blocks.WATER.getDefaultState();
        BlockState prismarine = Blocks.PRISMARINE.getDefaultState();
        BlockState air = Blocks.AIR.getDefaultState();

        BlockPos.Mutable m = new BlockPos.Mutable();

        // 1. Clear airspace and lay real ocean water basin beneath the entire track
        for (int dx = MIN_X; dx <= MAX_X; dx++) {
            for (int dz = MIN_Z; dz <= MAX_Z; dz++) {
                int wx = origin.getX() + dx;
                int wz = origin.getZ() + dz;
                m.set(wx, origin.getY() - 6, wz);
                world.setBlockState(m, prismarine, Block.NOTIFY_LISTENERS);
                for (int dy = -5; dy <= -3; dy++) {
                    m.set(wx, origin.getY() + dy, wz);
                    world.setBlockState(m, water, Block.NOTIFY_LISTENERS);
                }
                for (int dy = -2; dy <= 12; dy++) {
                    m.set(wx, origin.getY() + dy, wz);
                    world.setBlockState(m, air, Block.NOTIFY_LISTENERS);
                }
            }
        }

        // 2. Build connected road segments along the EXACT route: Start -> CP1..CP25 -> FINISH
        double prevX = START_X;
        double prevY = 0.0;
        double prevZ = START_Z;
        for (int i = 0; i < CP_COORDS.length; i++) {
            double nx = CP_COORDS[i][0];
            double ny = CP_COORDS[i][1];
            double nz = CP_COORDS[i][2];
            boolean isCity = (i < 5);
            boolean isBoostArm = (i == 23 || i == CP_COORDS.length - 1); // NE island straight & finish diagonal
            BlockState mainMat = isCity ? asphalt : red;
            BlockState edgeMat = isCity ? darkAsphalt : darkRed;
            buildSegment(world, origin, prevX, prevY, prevZ, nx, ny, nz, isCity ? 4 : 3, mainMat, edgeMat, lime, isBoostArm);
            // Support pillar under every checkpoint
            for (int dy = -5; dy < (int) ny; dy++) {
                set(world, origin, (int) Math.round(nx), dy, (int) Math.round(nz), asphalt);
            }
            prevX = nx;
            prevY = ny;
            prevZ = nz;
        }

        // 3. Extra starting grid pad around the green dot so all 16 cars fit comfortably
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                if (dx * dx + dz * dz <= 64) {
                    set(world, origin, START_X + dx, 0, START_Z + dz, asphalt);
                }
            }
        }

        // 4. White edge barriers near upper crossing (matches video 17:20)
        double[] crossPt = CP_COORDS[20];
        set(world, origin, (int) crossPt[0] - 4, (int) crossPt[1] + 1, (int) crossPt[2], white);
        set(world, origin, (int) crossPt[0] - 4, (int) crossPt[1] + 2, (int) crossPt[2], white);
        set(world, origin, (int) crossPt[0] + 4, (int) crossPt[1] + 1, (int) crossPt[2], white);
        set(world, origin, (int) crossPt[0] + 4, (int) crossPt[1] + 2, (int) crossPt[2], white);

        // 5. Iconic RED lattice arch over the NE arm approach (matches video 23:33-23:40)
        double[] neBase = CP_COORDS[22];
        double[] neTip = CP_COORDS[23];
        double axMid = (neBase[0] + neTip[0]) * 0.5;
        double azMid = (neBase[2] + neTip[2]) * 0.5;
        for (int step = -5; step <= 5; step++) {
            int ay = 2 + (int) Math.round(Math.cos(step * Math.PI / 10.0) * 7.0);
            int px = (int) Math.round(axMid + step);
            int pz = (int) Math.round(azMid - step * 0.5);
            set(world, origin, px, ay, pz - 3, red);
            set(world, origin, px, ay, pz + 3, red);
            if (step % 2 == 0) {
                for (int oz = -2; oz <= 2; oz++) {
                    set(world, origin, px, ay, pz + oz, (oz % 2 == 0) ? red : redGlass);
                }
            }
        }

        // 6. Yellow/black chevron turnaround sign at far NE island tip (CP 24)
        int tx = (int) Math.round(neTip[0]);
        int ty = (int) Math.round(neTip[1]);
        int tz = (int) Math.round(neTip[2]);
        for (int dy = 1; dy <= 4; dy++) {
            for (int ox = -1; ox <= 1; ox++) {
                set(world, origin, tx + ox, ty + dy, tz - 5, ((dy + Math.abs(ox)) % 2 == 0) ? yellow : black);
            }
        }

        // 7. Checkered black-and-white FINISH arch directly over the coastal finish flag
        double[] fin = CP_COORDS[CP_COORDS.length - 1];
        int fx = (int) Math.round(fin[0]);
        int fy = (int) Math.round(fin[1]);
        int fz = (int) Math.round(fin[2]);
        for (int ox = -4; ox <= 4; ox++) {
            set(world, origin, fx + ox, fy + 5, fz, ((ox & 1) == 0) ? white : black);
            set(world, origin, fx + ox, fy + 6, fz, ((ox & 1) == 0) ? black : white);
            set(world, origin, fx + ox, fy, fz, ((ox & 1) == 0) ? white : black);
        }
        for (int dy = 1; dy <= 6; dy++) {
            set(world, origin, fx - 4, fy + dy, fz, black);
            set(world, origin, fx + 4, fy + dy, fz, black);
        }
    }

    private static void buildSegment(ServerWorld world, BlockPos origin,
                                     double x0, double y0, double z0,
                                     double x1, double y1, double z1,
                                     int halfWidth, BlockState main, BlockState edge,
                                     BlockState lime, boolean boostStrip) {
        double dist = Math.hypot(x1 - x0, z1 - z0);
        int steps = Math.max(1, (int) Math.ceil(dist * 1.5));
        for (int s = 0; s <= steps; s++) {
            double t = s / (double) steps;
            double cx = x0 + (x1 - x0) * t;
            double cz = z0 + (z1 - z0) * t;
            int cy = (int) Math.round(y0 + (y1 - y0) * t);
            boolean isBoostHere = boostStrip && (t > 0.18 && t < 0.82) && (s % 12 < 5);
            for (int ox = -halfWidth; ox <= halfWidth; ox++) {
                for (int oz = -halfWidth; oz <= halfWidth; oz++) {
                    int r2 = ox * ox + oz * oz;
                    if (r2 <= halfWidth * halfWidth + 1) {
                        boolean outer = (r2 >= (halfWidth - 1) * (halfWidth - 1) + 2);
                        BlockState st = outer ? edge : (isBoostHere && r2 <= 2 ? lime : main);
                        set(world, origin, (int) Math.round(cx) + ox, cy, (int) Math.round(cz) + oz, st);
                    }
                }
            }
        }
    }

    private static void set(ServerWorld world, BlockPos origin, int dx, int dy, int dz, BlockState state) {
        world.setBlockState(origin.add(dx, dy, dz), state, Block.NOTIFY_LISTENERS);
    }
}
