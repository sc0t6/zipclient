package lol.zipclient.platform;

import lol.zipclient.hud.Hud;
import lol.zipclient.hud.Module;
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

    public static InputConstants.Key boundKey(KeyMapping mapping) {
        return KeyBindingHelper.getBoundKeyOf(mapping);
    }

    public static void vanilla(Module scoreboard, Module bossbar, Module title, Module chat) {
    }
}
