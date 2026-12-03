package lol.zipclient.platform;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.Map;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

public final class Video {
    public static final boolean FAST_RENDER = true;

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

    public static boolean opaque(BlockState state, BlockGetter level, BlockPos pos) {
        return state.isSolidRender();
    }
}
