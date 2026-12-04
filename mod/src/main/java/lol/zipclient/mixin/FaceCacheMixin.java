package lol.zipclient.mixin;

import lol.zipclient.Perf;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(Block.class)
public abstract class FaceCacheMixin {
    @ModifyConstant(method = "shouldRenderFace", constant = {@Constant(intValue = 256), @Constant(intValue = 2048)}, require = 1)
    private static int zipclient$cache(int size) {
        return Perf.faceCache(size);
    }
}
