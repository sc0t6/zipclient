package lol.zipclient.platform;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.Map;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;

public final class Video {
    private Video() {
    }

    public static String gpu() {
        return RenderSystem.getDevice().getDeviceInfo().name();
    }

    public static void options(Options o, Map<String, OptionInstance<?>> map) {
        map.put("cloudRange", o.cloudRange());
        map.put("leaves", o.cutoutLeaves());
        map.put("transparency", o.improvedTransparency());
        map.put("weather", o.weatherRadius());
        map.put("preset", o.graphicsPreset());
    }
}
