package lol.zipclient.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import lol.zipclient.Perf;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityCullMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private void zipclient$far(BlockEntity be, float delta, PoseStack pose, MultiBufferSource buffers, CallbackInfo ci) {
        if (Perf.hidden(be)) ci.cancel();
    }
}
