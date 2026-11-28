package lol.zipclient.platform;

import lol.zipclient.hud.Hud;
import lol.zipclient.hud.Module;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.ResourceLocation;

public final class Platform {
    private static KeyMapping.Category category;

    private Platform() {
    }

    public static KeyMapping key(String namespace, String name, int code) {
        if (category == null) category = KeyMapping.Category.register(ResourceLocation.fromNamespaceAndPath(namespace, "main"));
        int key = code < 0 ? InputConstants.UNKNOWN.getValue() : code;
        return KeyBindingHelper.registerKeyBinding(new KeyMapping(name, InputConstants.Type.KEYSYM, key, category));
    }

    public static void hud(String namespace, Consumer<Canvas> render) {
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, ResourceLocation.fromNamespaceAndPath(namespace, "hud"), (g, delta) -> render.accept(Canvas.of(g)));
    }

    public static InputConstants.Key boundKey(KeyMapping mapping) {
        return KeyBindingHelper.getBoundKeyOf(mapping);
    }

    public static void vanilla(Module scoreboard, Module bossbar, Module title, Module chat) {
        wrap(VanillaHudElements.SCOREBOARD, scoreboard);
        wrap(VanillaHudElements.BOSS_BAR, bossbar);
        wrap(VanillaHudElements.TITLE_AND_SUBTITLE, title);
        wrap(VanillaHudElements.CHAT, chat);
    }

    private static void wrap(ResourceLocation id, Module m) {
        HudElementRegistry.replaceElement(id, old -> (g, delta) -> Hud.transform(Canvas.of(g), m, () -> old.render(g, delta)));
    }
}
