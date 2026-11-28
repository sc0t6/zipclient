package lol.zipclient.mixin;

import lol.zipclient.hud.Modules;
import lol.zipclient.platform.Canvas;
import lol.zipclient.ui.Draw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayMixin {
    @Inject(method = "extractPingIcon", at = @At("HEAD"), cancellable = true, require = 0)
    private void zipclient$pingNumbers(GuiGraphicsExtractor g, int width, int x, int y, PlayerInfo info, CallbackInfo ci) {
        if (!Modules.PING.enabled() || !Modules.PING.flag("tab") || info.getLatency() < 0) return;
        ci.cancel();
        String text = Integer.toString(Math.min(9999, info.getLatency()));
        int color = Modules.PING.flag("colors") ? Modules.color(info.getLatency()) : 0xFFFFFFFF;
        Draw.plain(Canvas.of(g), text, x + width - 1 - Minecraft.getInstance().font.width(text) * 0.75f, y + 1, color, 0.75f);
    }
}
