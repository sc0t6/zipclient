package lol.zipclient.platform;

import com.mojang.blaze3d.pipeline.RenderTarget;
import java.lang.reflect.Field;
import lol.zipclient.ZipClient;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.GameRenderState;

public final class FastRender {
    private static final Field LEVEL = field();
    private static Object color;
    private static Object depth;

    private FastRender() {
    }

    private static Field field() {
        try {
            Field f = GameRenderState.class.getDeclaredField("shouldRenderLevel");
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    public static void arm(GameRenderer renderer) {
        color = null;
        depth = null;
        if (LEVEL == null || !ZipClient.config().fastRender) return;
        try {
            if (!LEVEL.getBoolean(renderer.gameRenderState())) return;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return;
        }
        RenderTarget target = renderer.mainRenderTarget();
        color = target.getColorTexture();
        depth = target.getDepthTexture();
    }

    public static boolean skip(Object c, Object d) {
        if (color == null || c != color || d != depth) return false;
        color = null;
        depth = null;
        return true;
    }
}
