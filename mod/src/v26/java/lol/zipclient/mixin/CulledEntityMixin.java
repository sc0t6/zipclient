package lol.zipclient.mixin;

import lol.zipclient.platform.Culling;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelExtractor.class)
public abstract class CulledEntityMixin {
    @Inject(method = "isEntityVisible(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDDFJ)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void zipclient$culled(Entity entity, Frustum frustum, double x, double y, double z, float delta, long time, CallbackInfoReturnable<Boolean> cir) {
        if (Culling.hidden(entity)) cir.setReturnValue(false);
    }

    @Inject(method = "isEntityVisible(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void zipclient$culledOld(Entity entity, Frustum frustum, double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if (Culling.hidden(entity)) cir.setReturnValue(false);
    }
}
