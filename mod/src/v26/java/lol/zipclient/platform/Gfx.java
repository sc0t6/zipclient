package lol.zipclient.platform;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.input.KeyEvent;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

public final class Gfx {
    private Gfx() {
    }

    public static int guiScale() {
        return Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
    }

    public static Object texture(String namespace, String path) {
        return Identifier.fromNamespaceAndPath(namespace, path);
    }

    public static Object dynamic(String namespace, String path, int w, int h, int[] argb) {
        NativeImage img = new NativeImage(w, h, true);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) img.setPixel(x, y, argb[y * w + x]);
        }
        Identifier id = Identifier.fromNamespaceAndPath(namespace, path);
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> path, img));
        return id;
    }

    public static Component text(String s, String namespace, String font) {
        FontDescription desc = new FontDescription.Resource(Identifier.fromNamespaceAndPath(namespace, font));
        return Component.literal(s).withStyle(st -> st.withFont(desc));
    }

    public static boolean debugOpen() {
        return Minecraft.getInstance().gui.hud.getDebugOverlay().showDebugScreen();
    }

    public static boolean hudHidden() {
        return Minecraft.getInstance().gui.hud.isHidden();
    }

    public static Screen screen() {
        return Minecraft.getInstance().gui.screen();
    }

    public static void open(Screen screen) {
        Minecraft.getInstance().gui.setScreen(screen);
    }

    public static long dayTime(Level level) {
        return level.getOverworldClockTime();
    }

    public static Object keyboardKey(int key, int scancode) {
        return InputConstants.getKey(new KeyEvent(key, scancode, 0));
    }

    public static Object mouseKey(int button) {
        int raw = button == 0 ? InputConstants.MOUSE_BUTTON_LEFT : button == 1 ? InputConstants.MOUSE_BUTTON_RIGHT : button == 2 ? InputConstants.MOUSE_BUTTON_MIDDLE : button;
        return InputConstants.Type.MOUSE.getOrCreate(raw);
    }

    public static Object unbound() {
        return InputConstants.UNKNOWN;
    }

    public static void bind(KeyMapping mapping, Object key) {
        mapping.setKey((InputConstants.Key) key);
        KeyMapping.resetMapping();
        Minecraft.getInstance().options.save();
    }

    public static boolean motionBlur() {
        return true;
    }

    public static void release(Object id) {
        Minecraft.getInstance().getTextureManager().release((Identifier) id);
    }
}
