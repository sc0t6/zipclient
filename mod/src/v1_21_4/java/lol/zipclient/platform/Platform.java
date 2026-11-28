package lol.zipclient.platform;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.KeyMapping;

public final class Platform {
    private Platform() {
    }

    public static KeyMapping key(String namespace, String name, int code) {
        int key = code < 0 ? InputConstants.UNKNOWN.getValue() : code;
        return KeyBindingHelper.registerKeyBinding(new KeyMapping(name, InputConstants.Type.KEYSYM, key, "key.category." + namespace + ".main"));
    }

    public static void hud(String namespace, Consumer<Canvas> render) {
        HudRenderCallback.EVENT.register((g, delta) -> render.accept(Canvas.of(g)));
    }
}
