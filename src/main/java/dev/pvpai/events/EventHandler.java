package dev.pvpai.events;

import dev.pvpai.ai.AiController;
import dev.pvpai.ai.memory.MemoryStore;
import dev.pvpai.config.ConfigManager;
import dev.pvpai.gui.AiScreen;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

/** All Fabric event wiring in one place. */
public final class EventHandler {
    private EventHandler() {}

    public static void register(AiController ai) {
        KeyBinding.Category cat = KeyBinding.Category.create(Identifier.of("pvpai", "main"));
        KeyBinding open = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("key.pvpai.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F6, cat));
        KeyBinding toggle = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("key.pvpai.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, cat));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (open.wasPressed()) {
                if (client.currentScreen instanceof AiScreen) client.setScreen(null);
                else if (client.currentScreen == null) client.setScreen(new AiScreen(ai));
            }
            while (toggle.wasPressed()) { if (client.player != null) ai.toggle(); }
            ai.tick();
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> ai.deactivateForWorldChange());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ai.onDisconnect());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            ai.deactivate();
            MemoryStore.save();
            ConfigManager.save();
        });
    }
}
