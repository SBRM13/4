package net.gta5phone;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

public class Gta5PhoneClient implements ClientModInitializer {
    public static final String MOD_ID = "gta5phone";

    private static KeyBinding togglePhoneKey;
    private static KeyBinding openMusicFolderKey;

    private static boolean prevLeft = false;
    private static boolean prevRight = false;
    private static boolean prevUp = false;
    private static boolean prevDown = false;
    private static boolean prevEnter = false;
    private static boolean prevBackspace = false;
    private static boolean prevDelete = false;
    private static boolean prevHornKey = false;
    private static long lastHornSentMs = 0L;

    @Override
    public void onInitializeClient() {
        PhoneSounds.register();
        RaceSessionClient.register();
        RaceNetworkClient.registerClientReceivers();
        GarageClientController.registerClientReceivers();
        GarageWorldRenderer.register();
        MusicPlayerManager.init();

        togglePhoneKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.gta5phone.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_CAPS_LOCK,
                "category.gta5phone"
        ));

        openMusicFolderKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.gta5phone.music_folder",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_M,
                "category.gta5phone"
        ));

        HudRenderCallback.EVENT.register(PhoneRenderer::render);
        ClientTickEvents.END_CLIENT_TICK.register(Gta5PhoneClient::onClientTick);
    }

    private static void onClientTick(MinecraftClient client) {
        // Music player runs continuously in the background even when phone is closed
        MusicPlayerManager.tick(client);

        if (client == null || client.player == null || client.world == null) {
            resetKeyStates();
            if (PhoneState.isOpen()) {
                PhoneState.forceClose();
            }
            return;
        }

        boolean lockKeys = RaceSessionClient.isInputLocked()
                || GarageClientController.isActive()
                || client.currentScreen instanceof RaceLobbyScreen
                || client.currentScreen instanceof RaceBettingScreen;
        boolean canTogglePhone = RaceSessionClient.isPhoneAllowed()
                && !GarageClientController.isActive()
                && !(client.currentScreen instanceof RaceLobbyScreen)
                && !(client.currentScreen instanceof RaceBettingScreen);

        while (openMusicFolderKey.wasPressed()) {
            if (!lockKeys) {
                MusicPlayerManager.openMusicFolder();
            }
        }

        while (togglePhoneKey.wasPressed()) {
            if (canTogglePhone && client.currentScreen == null) {
                PhoneState.toggle();
            }
        }

        // Full server-broadcast horn on a single press of E (Benefactor-Panto horn key)
        if (client.currentScreen == null && !GarageClientController.isActive()
                && client.player.hasVehicle() && GarageManager.isCarEntity(client.player.getVehicle())) {
            boolean hornDown = InputUtil.isKeyPressed(client.getWindow().getHandle(), GLFW.GLFW_KEY_E);
            if (hornDown) {
                silencePantoHornLoop(client, client.player.getVehicle());
            }
            if (hornDown && !prevHornKey) {
                long now = System.currentTimeMillis();
                if (now - lastHornSentMs >= 900L) {
                    lastHornSentMs = now;
                    try {
                        ClientPlayNetworking.send(HornPayload.INSTANCE);
                    } catch (Throwable ignored) {
                    }
                }
            }
            prevHornKey = hornDown;
        } else {
            prevHornKey = false;
        }

        if (client.currentScreen != null || !PhoneState.isOpen()) {
            resetKeyStates();
            return;
        }

        long handle = client.getWindow().getHandle();

        boolean left = InputUtil.isKeyPressed(handle, GLFW.GLFW_KEY_LEFT);
        boolean right = InputUtil.isKeyPressed(handle, GLFW.GLFW_KEY_RIGHT);
        boolean up = InputUtil.isKeyPressed(handle, GLFW.GLFW_KEY_UP);
        boolean down = InputUtil.isKeyPressed(handle, GLFW.GLFW_KEY_DOWN);
        boolean enter = InputUtil.isKeyPressed(handle, GLFW.GLFW_KEY_ENTER)
                || InputUtil.isKeyPressed(handle, GLFW.GLFW_KEY_KP_ENTER);
        boolean backspace = InputUtil.isKeyPressed(handle, GLFW.GLFW_KEY_BACKSPACE);
        boolean delete = InputUtil.isKeyPressed(handle, GLFW.GLFW_KEY_DELETE);

        boolean onHome = (PhoneState.getActiveApp() == null);
        if (left && !prevLeft) {
            PhoneState.navigate(-1);
        }
        if (right && !prevRight) {
            PhoneState.navigate(1);
        }
        if (up && !prevUp) {
            PhoneState.navigate(onHome ? -2 : -1);
        }
        if (down && !prevDown) {
            PhoneState.navigate(onHome ? 2 : 1);
        }
        if (enter && !prevEnter) {
            PhoneState.select();
        }
        if (backspace && !prevBackspace) {
            PhoneState.back();
        }
        if (delete && !prevDelete) {
            PhoneState.deletePressed();
        }

        prevLeft = left;
        prevRight = right;
        prevUp = up;
        prevDown = down;
        prevEnter = enter;
        prevBackspace = backspace;
        prevDelete = delete;
    }


    private static void silencePantoHornLoop(MinecraftClient client, net.minecraft.entity.Entity vehicle) {
        try {
            Class<?> hornLoopCls = Class.forName("pico.HornLoop");
            java.lang.reflect.Field loopsField = hornLoopCls.getDeclaredField("loops");
            loopsField.setAccessible(true);
            Object mapObj = loopsField.get(null);
            if (mapObj instanceof java.util.Map<?, ?> loops) {
                Object loop = loops.remove(vehicle);
                if (loop instanceof net.minecraft.client.sound.SoundInstance si && client.getSoundManager() != null) {
                    client.getSoundManager().stop(si);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void resetKeyStates() {
        prevLeft = false;
        prevRight = false;
        prevUp = false;
        prevDown = false;
        prevEnter = false;
        prevBackspace = false;
        prevDelete = false;
    }
}
