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
        return RenderSystem.getDevice().getRenderer();
    }

    public static void options(Options o, Map<String, OptionInstance<?>> map) {
        map.put("graphics", o.graphicsMode());
        map.put("cloudRange", o.cloudRange());
    }

    public static boolean opaque(BlockState state, BlockGetter level, BlockPos pos) {
        return state.isSolidRender();
    }
}
