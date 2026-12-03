package lol.zipclient.mixin;

import com.llamalad7.mixinextras.injector.WrapWithCondition;
import lol.zipclient.Perf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = {"com.mojang.blaze3d.opengl.GlCommandEncoder", "com.mojang.renderpearl.backend.opengl.GlCommandEncoder"})
public abstract class PassMixin {
    @WrapWithCondition(method = {"submitRenderPass", "clearColorTexture", "clearColorAndDepthTextures", "clearDepthTexture"}, at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/opengl/GlStateManager;_glBindFramebuffer(II)V"), require = 0)
    private boolean zipclient$unbind(int target, int fbo) {
        return fbo != 0 || target != 36160 || !Perf.keepFramebuffer();
    }

    @WrapWithCondition(method = {"submitRenderPass", "clearColorTexture", "clearColorAndDepthTextures", "clearDepthTexture"}, at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;_glBindFramebuffer(II)V"), require = 0)
    private boolean zipclient$unbindPearl(int target, int fbo) {
        return fbo != 0 || target != 36160 || !Perf.keepFramebuffer();
    }
}
