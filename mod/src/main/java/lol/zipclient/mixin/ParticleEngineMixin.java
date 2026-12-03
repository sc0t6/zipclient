package lol.zipclient.mixin;

import lol.zipclient.Perf;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleEngine.class)
public abstract class ParticleEngineMixin {
    @Inject(method = "add", at = @At("HEAD"), cancellable = true, require = 0)
    private void zipclient$limit(Particle particle, CallbackInfo ci) {
        ParticleAccessor p = (ParticleAccessor) particle;
        if (!Perf.particle(p.zipclient$x(), p.zipclient$y(), p.zipclient$z())) ci.cancel();
    }
}
