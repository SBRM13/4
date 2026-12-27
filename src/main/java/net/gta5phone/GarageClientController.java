package net.gta5phone;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Client-side controller for Los Santos Customs:
 * - Tracks current animation phase (0 = inactive, 1 = entering, 2 = tuning UI open, 3 = exiting)
 * - Smoothly eases camera position and look-at target between 7 interior camera presets
 * - All presets are verified to stay well inside the 13x15x7 bay (no clipping into walls, floor, or ceiling)
 * - Hides HUD / hotbar and hand during the garage sequence
 */
public final class GarageClientController {
    public record CameraPreset(String name, double fwd, double right, double up, double lookY, double panelShiftRight) {
    }

    // Garage interior clearance relative to spot (d=7, s=0, spotY=floor+1.05):
    //   fwd: [-4.8 .. +4.8]  (door inner face at d=0.04, back wall at d=14, lift at d=12)
    //   right: [-8.0 .. +4.4] (left wing wall at s=-10, right wall at s=+6)
    //   up: [0.65 .. 4.10]   (ceiling bottom at spotY + 5.95)
    public static final CameraPreset[] CAMERA_PRESETS = new CameraPreset[]{
            new CameraPreset("3/4 спереди справа",  3.35,  3.05, 1.65, 0.72, -0.35),
            new CameraPreset("3/4 спереди слева",   3.35, -3.25, 1.65, 0.72, -0.35),
            new CameraPreset("Спереди",             4.15,  0.00, 1.05, 0.68, -0.35),
            new CameraPreset("Сбоку справа",        0.00,  4.25, 1.12, 0.70,  0.00),
            new CameraPreset("Сбоку слева",         0.00, -4.45, 1.12, 0.70,  0.00),
            new CameraPreset("3/4 сзади",          -3.55,  2.85, 1.50, 0.72, -0.30),
            new CameraPreset("Сверху",              2.75,  2.65, 3.75, 0.55, -0.25)
    };

    private static int phase = 0; // 0=inactive, 1=entering, 2=tuning, 3=exiting
    private static double spotX, spotY, spotZ;
    private static int dirX = 0, dirZ = 1;
    private static FullCarTuning initialTuning = FullCarTuning.DEFAULT;

    private static int currentPresetIndex = 0;

    private static Vec3d currentCamPos = null;
    private static Vec3d currentLookAt = null;
    private static long lastNanos = System.nanoTime();

    private static boolean prevHudHidden = false;
    private static boolean hudOverridden = false;

    private GarageClientController() {
    }

    public static void registerClientReceivers() {
        ClientPlayNetworking.registerGlobalReceiver(GarageNetwork.SyncSavedCarConfigPayload.ID, (payload, ctx) ->
                ctx.client().execute(() -> {
                    FullCarTuning full = payload.tuning().normalized();
                    RaceLobbyData.setLocalCarConfig(full.primaryColor(), full.secondaryColor(), full.emblemId());
                    if (ctx.client().player != null) {
                        RaceTrackManager.setPlayerCarConfig(ctx.client().player.getUuid(),
                                full.primaryColor(), full.secondaryColor(), full.emblemId());
                    }
                }));

        ClientPlayNetworking.registerGlobalReceiver(GarageNetwork.GarageStatePayload.ID, (payload, ctx) ->
                ctx.client().execute(() -> handleStateUpdate(ctx.client(), payload)));
    }

    private static void handleStateUpdate(MinecraftClient client, GarageNetwork.GarageStatePayload p) {
        int prevPhase = phase;
        phase = p.phase();
        spotX = p.spotX();
        spotY = p.spotY();
        spotZ = p.spotZ();
        dirX = p.dirX();
        dirZ = p.dirZ();
        initialTuning = p.tuning().normalized();

        if (client == null) {
            return;
        }

        if (phase == 1) {
            PhoneState.forceClose();
            if (!hudOverridden) {
                prevHudHidden = client.options.hudHidden;
                hudOverridden = true;
            }
            client.options.hudHidden = true;
            if (client.currentScreen != null) {
                client.setScreen(null);
            }
            if (prevPhase == 0) {
                currentPresetIndex = 0;
                currentCamPos = null;
                currentLookAt = null;
                lastNanos = System.nanoTime();
            }
        } else if (phase == 2) {
            if (!hudOverridden) {
                prevHudHidden = client.options.hudHidden;
                hudOverridden = true;
            }
            client.options.hudHidden = true;
            currentPresetIndex = 0;
            client.setScreen(new GarageTuningScreen(initialTuning));
        } else if (phase == 3) {
            if (client.currentScreen instanceof GarageTuningScreen) {
                client.setScreen(null);
            }
            if (hudOverridden) {
                client.options.hudHidden = true;
            }
        } else {
            if (client.currentScreen instanceof GarageTuningScreen) {
                client.setScreen(null);
            }
            if (hudOverridden) {
                client.options.hudHidden = prevHudHidden;
                hudOverridden = false;
            }
            currentCamPos = null;
            currentLookAt = null;
        }
    }

    public static void cycleCameraPreset(int delta) {
        currentPresetIndex = Math.floorMod(currentPresetIndex + delta, CAMERA_PRESETS.length);
    }

    public static int getCameraPresetIndex() {
        return currentPresetIndex;
    }

    public static String getCurrentPresetName() {
        return CAMERA_PRESETS[Math.floorMod(currentPresetIndex, CAMERA_PRESETS.length)].name();
    }

    public static boolean isActive() {
        return phase != 0;
    }

    public static int getPhase() {
        return phase;
    }

    public static boolean shouldOverrideCamera() {
        return phase == 1 || phase == 2 || phase == 3;
    }

    public static void updateCameraSmooth() {
        long now = System.nanoTime();
        float dt = (now - lastNanos) / 1_000_000_000.0f;
        lastNanos = now;
        if (dt < 0.0f) dt = 0.0f;
        if (dt > 0.05f) dt = 0.05f;

        // Basis vectors: fwd points into the garage (car's front direction); right points to the car's right side
        double fx = dirX;
        double fz = dirZ;
        double rx = -dirZ;
        double rz = dirX;

        Vec3d desiredPos;
        Vec3d desiredLook;

        if (phase == 1) {
            // Wide establishing interior shot watching the car roll in
            desiredPos = new Vec3d(
                    spotX + fx * 4.35 + rx * 3.15,
                    spotY + 2.10,
                    spotZ + fz * 4.35 + rz * 3.15
            );
            desiredLook = new Vec3d(spotX, spotY + 0.72, spotZ);
        } else if (phase == 3) {
            // Rear-quarter shot watching the car roll out through the open door
            desiredPos = new Vec3d(
                    spotX - fx * 3.85 + rx * 2.95,
                    spotY + 1.85,
                    spotZ - fz * 3.85 + rz * 2.95
            );
            desiredLook = new Vec3d(spotX - fx * 1.2, spotY + 0.75, spotZ - fz * 1.2);
        } else {
            CameraPreset preset = CAMERA_PRESETS[Math.floorMod(currentPresetIndex, CAMERA_PRESETS.length)];
            desiredPos = new Vec3d(
                    spotX + fx * preset.fwd + rx * preset.right,
                    spotY + preset.up,
                    spotZ + fz * preset.fwd + rz * preset.right
            );
            desiredLook = new Vec3d(
                    spotX + rx * preset.panelShiftRight,
                    spotY + preset.lookY,
                    spotZ + rz * preset.panelShiftRight
            );
        }

        if (currentCamPos == null || currentLookAt == null) {
            currentCamPos = desiredPos;
            currentLookAt = desiredLook;
        } else {
            // Exponential smoothing for silky preset transitions
            float ck = 1.0f - (float) Math.exp(-dt * 5.8f);
            currentCamPos = new Vec3d(
                    MathHelper.lerp(ck, currentCamPos.x, desiredPos.x),
                    MathHelper.lerp(ck, currentCamPos.y, desiredPos.y),
                    MathHelper.lerp(ck, currentCamPos.z, desiredPos.z)
            );
            currentLookAt = new Vec3d(
                    MathHelper.lerp(ck, currentLookAt.x, desiredLook.x),
                    MathHelper.lerp(ck, currentLookAt.y, desiredLook.y),
                    MathHelper.lerp(ck, currentLookAt.z, desiredLook.z)
            );
        }
    }

    public static Vec3d getCameraPos() {
        updateCameraSmooth();
        return currentCamPos;
    }

    public static Vec3d getCameraLookAt() {
        return currentLookAt != null ? currentLookAt : new Vec3d(spotX, spotY + 0.72, spotZ);
    }

    public static float getCameraYaw(Vec3d camPos, Vec3d target) {
        double dx = target.x - camPos.x;
        double dz = target.z - camPos.z;
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    public static float getCameraPitch(Vec3d camPos, Vec3d target) {
        double dx = target.x - camPos.x;
        double dy = target.y - camPos.y;
        double dz = target.z - camPos.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        return (float) -Math.toDegrees(Math.atan2(dy, Math.max(0.0001, horiz)));
    }

    public static void sendPreview(FullCarTuning tuning) {
        try {
            ClientPlayNetworking.send(new GarageNetwork.GaragePreviewConfigPayload(tuning.normalized()));
        } catch (Throwable ignored) {
        }
    }

    public static void sendSaveAndExit(FullCarTuning tuning) {
        FullCarTuning safe = tuning.normalized();
        RaceLobbyData.setLocalCarConfig(safe.primaryColor(), safe.secondaryColor(), safe.emblemId());
        MinecraftClient client = MinecraftClient.getInstance();
        if (client != null && client.player != null) {
            RaceTrackManager.setPlayerCarConfig(client.player.getUuid(),
                    safe.primaryColor(), safe.secondaryColor(), safe.emblemId());
        }
        try {
            ClientPlayNetworking.send(new GarageNetwork.GarageSaveAndExitPayload(safe));
        } catch (Throwable ignored) {
        }
    }

    public static void sendCancelExit() {
        try {
            ClientPlayNetworking.send(GarageNetwork.GarageCancelExitPayload.INSTANCE);
        } catch (Throwable ignored) {
        }
    }
}
