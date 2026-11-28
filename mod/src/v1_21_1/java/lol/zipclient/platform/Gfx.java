package lol.zipclient.platform;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

public final class Gfx {
    private Gfx() {
    }

    public static int guiScale() {
        return Math.max(1, (int) Minecraft.getInstance().getWindow().getGuiScale());
    }

    public static Object texture(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }

    public static Object dynamic(String namespace, String path, int w, int h, int[] argb) {
        NativeImage img = new NativeImage(w, h, true);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = argb[y * w + x];
                img.setPixelRGBA(x, y, (c & 0xFF00FF00) | (c >> 16 & 255) | (c & 255) << 16);
            }
        }
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(namespace, path);
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(img));
        return id;
    }

    public static Component text(String s, String namespace, String font) {
        ResourceLocation desc = ResourceLocation.fromNamespaceAndPath(namespace, font);
        return Component.literal(s).withStyle(st -> st.withFont(desc));
    }

    public static boolean debugOpen() {
        return Minecraft.getInstance().getDebugOverlay().showDebugScreen();
    }

    public static boolean hudHidden() {
        return Minecraft.getInstance().options.hideGui;
    }

    public static Screen screen() {
        return Minecraft.getInstance().screen;
    }

    public static void open(Screen screen) {
        Minecraft.getInstance().setScreen(screen);
    }

    public static long dayTime(Level level) {
        return level.getDayTime();
    }
}
