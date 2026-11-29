package lol.zipclient.mixin;

import lol.zipclient.platform.FastRender;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class FrameClearMixin {
    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void zipclient$arm(CallbackInfo ci) {
        FastRender.arm((GameRenderer) (Object) this);
    }
}
