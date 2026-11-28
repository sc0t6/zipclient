package lol.zipclient.hud;

import lol.zipclient.platform.Gfx;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

public final class Nametags {
    private Nametags() {
    }

    public static Boolean decide(Entity entity) {
        if (!Modules.NAMETAGS.enabled() || !(entity instanceof Player)) return null;
        Minecraft mc = Minecraft.getInstance();
        if (entity == mc.player) return Modules.NAMETAGS.flag("own") && !Gfx.hudHidden() && !entity.isInvisible() ? Boolean.TRUE : null;
        return Modules.NAMETAGS.flag("hide") ? Boolean.FALSE : null;
    }
}
