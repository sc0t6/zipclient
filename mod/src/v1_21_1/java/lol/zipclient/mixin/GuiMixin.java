package lol.zipclient.mixin;

import lol.zipclient.hud.Hud;
import lol.zipclient.hud.Modules;
import lol.zipclient.platform.Canvas;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class GuiMixin {
    @Unique
    private boolean zipclient$score;
    @Unique
    private boolean zipclient$title;
    @Unique
    private boolean zipclient$chat;

    @Inject(method = "renderScoreboardSidebar", at = @At("HEAD"), require = 0)
    private void zipclient$scoreStart(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        zipclient$score = Hud.begin(Canvas.of(g), Modules.SCOREBOARD);
    }

    @Inject(method = "renderScoreboardSidebar", at = @At("RETURN"), require = 0)
    private void zipclient$scoreEnd(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        if (zipclient$score) Hud.end(Canvas.of(g));
        zipclient$score = false;
    }

    @Inject(method = "renderTitle", at = @At("HEAD"), require = 0)
    private void zipclient$titleStart(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        zipclient$title = Hud.begin(Canvas.of(g), Modules.TITLE);
    }

    @Inject(method = "renderTitle", at = @At("RETURN"), require = 0)
    private void zipclient$titleEnd(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        if (zipclient$title) Hud.end(Canvas.of(g));
        zipclient$title = false;
    }

    @Inject(method = "renderChat", at = @At("HEAD"), require = 0)
    private void zipclient$chatStart(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        zipclient$chat = Hud.begin(Canvas.of(g), Modules.CHAT);
    }

    @Inject(method = "renderChat", at = @At("RETURN"), require = 0)
    private void zipclient$chatEnd(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        if (zipclient$chat) Hud.end(Canvas.of(g));
        zipclient$chat = false;
    }
}
