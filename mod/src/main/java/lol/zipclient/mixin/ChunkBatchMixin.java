package lol.zipclient.mixin;

import lol.zipclient.Perf;
import net.minecraft.client.multiplayer.ChunkBatchSizeCalculator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(ChunkBatchSizeCalculator.class)
public abstract class ChunkBatchMixin {
    @ModifyConstant(method = "getDesiredChunksPerTick", constant = @Constant(doubleValue = 7000000.0), require = 0)
    private double zipclient$budget(double vanilla) {
        return Perf.chunkBudget();
    }
}
