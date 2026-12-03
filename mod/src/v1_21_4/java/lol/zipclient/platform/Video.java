package lol.zipclient.platform;

import com.mojang.blaze3d.platform.GlUtil;
import java.util.Map;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;

public final class Video {
    private Video() {
    }

    public static String gpu() {
        return GlUtil.getRenderer();
    }

    public static void options(Options o, Map<String, OptionInstance<?>> map) {
        map.put("graphics", o.graphicsMode());
    }
}
