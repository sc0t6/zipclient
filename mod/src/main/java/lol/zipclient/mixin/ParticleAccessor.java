package lol.zipclient.mixin;

import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Particle.class)
public interface ParticleAccessor {
    @Accessor("x")
    double zipclient$x();

    @Accessor("y")
    double zipclient$y();

    @Accessor("z")
    double zipclient$z();
}
