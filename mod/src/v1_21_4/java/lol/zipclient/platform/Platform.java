package lol.zipclient.platform;

import lol.zipclient.hud.Hud;
import lol.zipclient.hud.Module;
import net.fabricmc.fabric.api.client.rendering.v1.HudLayerRegistrationCallback;
import net.fabricmc.fabric.api.client.rendering.v1.IdentifiedLayer;
import net.minecraft.resources.ResourceLocation;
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
        HudLayerRegistrationCallback.EVENT.register(drawer -> {
            wrap(drawer, IdentifiedLayer.SCOREBOARD, scoreboard);
            wrap(drawer, IdentifiedLayer.BOSS_BAR, bossbar);
            wrap(drawer, IdentifiedLayer.TITLE_AND_SUBTITLE, title);
            wrap(drawer, IdentifiedLayer.CHAT, chat);
        });
    }

    private static void wrap(net.fabricmc.fabric.api.client.rendering.v1.LayeredDrawerWrapper drawer, ResourceLocation id, Module m) {
        drawer.replaceLayer(id, layer -> IdentifiedLayer.of(layer.id(), (g, delta) -> Hud.transform(Canvas.of(g), m, () -> layer.render(g, delta))));
    }
}
