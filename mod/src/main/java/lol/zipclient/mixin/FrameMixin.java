package lol.zipclient.mixin;

import lol.zipclient.Crowd;
import lol.zipclient.FastMath;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class FrameMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void zipclient$frame(CallbackInfo ci) {
        Crowd.frame();
        FastMath.begin();
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void zipclient$frameEnd(CallbackInfo ci) {
        FastMath.end();
    }
}
