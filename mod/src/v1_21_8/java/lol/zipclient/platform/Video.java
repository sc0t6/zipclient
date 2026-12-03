package lol.zipclient.platform;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.Map;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;

public final class Video {
    private Video() {
    }

    public static String gpu() {
        return RenderSystem.getDevice().getRenderer();
    }

    public static void options(Options o, Map<String, OptionInstance<?>> map) {
        map.put("graphics", o.graphicsMode());
        map.put("cloudRange", o.cloudRange());
    }
}
