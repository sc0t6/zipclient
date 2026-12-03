package lol.zipclient.mixin;

import lol.zipclient.Perf;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityCullMixin {
    @Inject(method = "tryExtractRenderState", at = @At("HEAD"), cancellable = true, require = 0)
    private void zipclient$far(BlockEntity be, float delta, ModelFeatureRenderer.CrumblingOverlay crumbling, boolean outline, CallbackInfoReturnable<BlockEntityRenderState> cir) {
        if (Perf.hidden(be)) cir.setReturnValue(null);
    }
}
