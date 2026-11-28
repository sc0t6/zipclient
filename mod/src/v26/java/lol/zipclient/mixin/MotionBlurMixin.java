package lol.zipclient.mixin;

import com.mojang.blaze3d.resource.CrossFrameResourcePool;
import lol.zipclient.hud.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class MotionBlurMixin {
    @Shadow
    @Final
    private CrossFrameResourcePool resourcePool;

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;doEntityOutline()V", shift = At.Shift.AFTER), require = 0)
    private void zipclient$afterOutline(CallbackInfo ci) {
        zipclient$blur();
    }

    @Inject(method = "applyPostEffects", at = @At("HEAD"), require = 0)
    private void zipclient$beforePost(CallbackInfo ci) {
        zipclient$blur();
    }

    @Unique
    private void zipclient$blur() {
        if (!Modules.MOTION_BLUR.enabled()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        int level = Math.max(0, Math.min(3, Math.round(Modules.MOTION_BLUR.value("strength"))));
        PostChain chain = mc.getShaderManager().getPostChain(Identifier.fromNamespaceAndPath("zipclient", "motion_blur_" + level), LevelTargetBundle.MAIN_TARGETS);
        if (chain != null) chain.process(mc.gameRenderer.mainRenderTarget(), resourcePool);
    }
}
