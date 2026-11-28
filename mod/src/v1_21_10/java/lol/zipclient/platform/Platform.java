package lol.zipclient.platform;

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
}
