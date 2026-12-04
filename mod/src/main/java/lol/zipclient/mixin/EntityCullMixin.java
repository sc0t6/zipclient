package lol.zipclient.mixin;

import lol.zipclient.Crowd;
import lol.zipclient.Occlusion;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
public abstract class EntityCullMixin {
    @Inject(method = "shouldRender(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z", at = @At("RETURN"), cancellable = true, require = 0)
    private void zipclient$occlude(Entity entity, Frustum frustum, double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        Occlusion.camera(x, y, z);
        if (cir.getReturnValueZ() && (Occlusion.hidden(entity) || Crowd.hidden(entity, x, y, z))) cir.setReturnValue(false);
    }

    @Inject(method = "shouldRender(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDDF)Z", at = @At("RETURN"), cancellable = true, require = 0)
    private void zipclient$occludeTick(Entity entity, Frustum frustum, double x, double y, double z, float tick, CallbackInfoReturnable<Boolean> cir) {
        Occlusion.camera(x, y, z);
        if (cir.getReturnValueZ() && (Occlusion.hidden(entity) || Crowd.hidden(entity, x, y, z))) cir.setReturnValue(false);
    }
}
