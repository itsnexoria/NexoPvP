package dev.pvpai.client;

import dev.pvpai.ai.AiController;
import dev.pvpai.ai.memory.MemoryStore;
import dev.pvpai.config.ConfigManager;
import dev.pvpai.events.EventHandler;
import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PvpAiClient implements ClientModInitializer {
    public static final String MOD_ID = "pvpai";
    public static final Logger LOG = LoggerFactory.getLogger("PvpAI");
    public static AiController controller;

    @Override
    public void onInitializeClient() {
        ConfigManager.load();
        MemoryStore.load();
        controller = new AiController();
        EventHandler.register(controller);
        LOG.info("PvP AI initialised (F6 opens the control panel)");
    }
}
