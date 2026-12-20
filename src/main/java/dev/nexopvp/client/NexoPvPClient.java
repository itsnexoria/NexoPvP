package dev.nexopvp.client;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.ai.memory.MemoryStore;
import dev.nexopvp.config.ConfigManager;
import dev.nexopvp.events.EventHandler;
import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NexoPvPClient implements ClientModInitializer {
    public static final String MOD_ID = "nexopvp";
    public static final Logger LOG = LoggerFactory.getLogger("NexoPvP");
    public static AiController controller;

    @Override
    public void onInitializeClient() {
        ConfigManager.load();
        dev.nexopvp.config.Secrets.load();
        MemoryStore.load();
        controller = new AiController();
        EventHandler.register(controller);
        LOG.info("NexoPvP initialised (F6 opens the control panel)");
    }
}
