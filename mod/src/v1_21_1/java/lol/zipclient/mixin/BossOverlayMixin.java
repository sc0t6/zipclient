package lol.zipclient.mixin;

import lol.zipclient.hud.Hud;
import lol.zipclient.hud.Modules;
import lol.zipclient.platform.Canvas;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.BossHealthOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BossHealthOverlay.class)
public abstract class BossOverlayMixin {
    @Unique
    private boolean zipclient$moved;

    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void zipclient$start(GuiGraphics g, CallbackInfo ci) {
        zipclient$moved = Hud.begin(Canvas.of(g), Modules.BOSSBAR);
    }

    @Inject(method = "render", at = @At("RETURN"), require = 0)
    private void zipclient$end(GuiGraphics g, CallbackInfo ci) {
        if (zipclient$moved) Hud.end(Canvas.of(g));
        zipclient$moved = false;
    }
}
