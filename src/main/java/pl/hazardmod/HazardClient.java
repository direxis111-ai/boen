package pl.hazardmod;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

public class HazardClient implements ClientModInitializer {
    public static KeyBinding openKey;
    public static KeyBinding settingsKey;

    @Override
    public void onInitializeClient() {
        Game.init();
        openKey = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("key.hazardmod.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, "category.hazardmod"));
        settingsKey = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("key.hazardmod.settings", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_U, "category.hazardmod"));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            Game.onTick(mc);
            while (openKey.wasPressed()) {
                if (mc.currentScreen == null && mc.player != null) mc.setScreen(new RouletteScreen());
            }
            while (settingsKey.wasPressed()) {
                if (mc.currentScreen == null && mc.player != null) mc.setScreen(new SettingsScreen(null));
            }
        });

        // wiadomosci systemowe serwera (np. "Otrzymano $10.00 od Nick")
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) Game.onChat(MinecraftClient.getInstance(), message.getString());
        });

        // maly pasek z pula i czasem, gdy zadne menu nie jest otwarte
        HudRenderCallback.EVENT.register((ctx, tickCounter) -> {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (!Config.I.hud || !Config.I.enabled || mc.currentScreen != null || mc.player == null) return;
            double total = 0;
            for (double v : Game.displayMap().values()) total += v;
            long left = Math.max(0, (Game.nextDrawMs - System.currentTimeMillis() + 999) / 1000);
            String t = Game.phase == Game.Phase.IDLE
                    ? "\u00a76\u00a7lHAZARD \u00a78| \u00a7fPula \u00a7a" + Util.fmt(total) + "$ \u00a78| \u00a7fza \u00a7e" + Util.time(left)
                      + " \u00a78| \u00a7b" + Game.entries.size() + " graczy \u00a78| \u00a77[J]"
                    : "\u00a76\u00a7lHAZARD \u00a78| \u00a7e\u00a7lLOSOWANIE... \u00a77[J]";
            int w = mc.textRenderer.getWidth(t);
            int hue = (int) ((System.currentTimeMillis() / 20) % 360);
            int col = 0xFF000000 | MathHelper.hsvToRgb(hue / 360f, 0.8f, 1f);
            ctx.fill(4, 4, 4 + w + 8, 18, 0xA0000000);
            ctx.fill(4, 17, 4 + w + 8, 18, col);
            ctx.drawTextWithShadow(mc.textRenderer, t, 8, 7, 0xFFFFFFFF);
        });
    }
}
