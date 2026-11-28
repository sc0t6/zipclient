package lol.zipclient;

import lol.zipclient.hud.Hud;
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
import com.mojang.blaze3d.platform.InputConstants;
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
        Platform.hud(ID, Hud::render);
        ClientTickEvents.END_CLIENT_TICK.register(ZipClient::tick);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> joined = System.currentTimeMillis());
    }

    private static void tick(Minecraft mc) {
        if (mc.player != null) Hud.tick(mc);
        while (menuKey.consumeClick()) {
            if (Gfx.screen() == null) Gfx.open(new ZipScreen(null));
        }
        while (hudKey.consumeClick()) {
            if (Gfx.screen() == null) Gfx.open(new HudEditScreen(null));
        }
    }
}
