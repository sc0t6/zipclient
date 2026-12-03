package lol.zipclient;

import com.mojang.blaze3d.platform.InputConstants;
import lol.zipclient.hud.Hud;
import lol.zipclient.hud.Module;
import lol.zipclient.hud.Modules;
import lol.zipclient.platform.Gfx;
import lol.zipclient.platform.Platform;
import lol.zipclient.ui.HudEditScreen;
import lol.zipclient.ui.ZipScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ZipClient implements ClientModInitializer {
    public static final String ID = "zipclient";
    public static final Logger LOG = LoggerFactory.getLogger("Zip Client");
    public static String version = "";
    public static long joined;
    private static Config config;
    public static KeyMapping menuKey;
    public static KeyMapping hudKey;

    public static Config config() {
        if (config == null) config = Config.load();
        return config;
    }

    @Override
    public void onInitializeClient() {
        version = FabricLoader.getInstance().getModContainer(ID).map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("");
        config();
        menuKey = Platform.key(ID, "key.zipclient.menu", InputConstants.KEY_RSHIFT);
        hudKey = Platform.key(ID, "key.zipclient.hud", -1);
        for (Module m : Modules.ALL) m.key = Platform.key(ID, "key.zipclient.toggle." + m.id, -1);
        Platform.hud(ID, Hud::render);
        Platform.vanilla(Modules.SCOREBOARD, Modules.BOSSBAR, Modules.TITLE, Modules.CHAT);
        ClientTickEvents.END_CLIENT_TICK.register(ZipClient::tick);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> joined = System.currentTimeMillis());
    }

    private static void tick(Minecraft mc) {
        Perf.tick(mc);
        if (mc.player != null) Hud.tick(mc);
        while (menuKey.consumeClick()) {
            if (Gfx.screen() == null) Gfx.open(new ZipScreen(null));
        }
        while (hudKey.consumeClick()) {
            if (Gfx.screen() == null) Gfx.open(new HudEditScreen(null));
        }
        boolean changed = false;
        for (Module m : Modules.ALL) {
            while (m.key.consumeClick()) {
                if (Gfx.screen() != null || !m.available()) continue;
                m.setEnabled(!m.enabled());
                changed = true;
            }
        }
        if (changed) config().save();
    }
}
