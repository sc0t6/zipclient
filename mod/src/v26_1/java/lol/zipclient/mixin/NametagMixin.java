package lol.zipclient.mixin;

import lol.zipclient.hud.Nametags;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AvatarRenderer.class)
public abstract class NametagMixin {
    @Inject(method = "shouldShowName(Lnet/minecraft/world/entity/Avatar;D)Z", at = @At("RETURN"), cancellable = true, require = 0)
    private void zipclient$names(net.minecraft.world.entity.Avatar entity, double distance, CallbackInfoReturnable<Boolean> cir) {
        Boolean value = Nametags.decide(entity);
        if (value != null) cir.setReturnValue(value);
    }
}
