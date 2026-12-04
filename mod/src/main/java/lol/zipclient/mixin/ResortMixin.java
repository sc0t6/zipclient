package lol.zipclient.mixin;

import lol.zipclient.Perf;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(LevelRenderer.class)
public abstract class ResortMixin {
    @ModifyConstant(method = {"renderSectionLayer", "scheduleTranslucentSectionResort"}, constant = @Constant(intValue = 15), require = 0)
    private int zipclient$resorts(int limit) {
        return Perf.resorts();
    }
}
