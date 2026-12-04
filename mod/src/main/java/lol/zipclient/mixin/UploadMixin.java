package lol.zipclient.mixin;

import java.util.Queue;
import lol.zipclient.Perf;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SectionRenderDispatcher.class)
public abstract class UploadMixin {
    @Unique
    private long zipclient$until;

    @Inject(method = "uploadAllPendingUploads", at = @At("HEAD"), require = 0)
    private void zipclient$start(CallbackInfo ci) {
        Perf.uploads = true;
        long budget = Perf.uploadBudget();
        zipclient$until = budget <= 0 ? Long.MAX_VALUE : System.nanoTime() + budget;
    }

    @Redirect(method = "uploadAllPendingUploads", at = @At(value = "INVOKE", target = "Ljava/util/Queue;poll()Ljava/lang/Object;", ordinal = 0), require = 0)
    private Object zipclient$next(Queue<?> queue) {
        if (zipclient$until != Long.MAX_VALUE && System.nanoTime() > zipclient$until) {
            zipclient$until = Long.MAX_VALUE;
            return null;
        }
        return queue.poll();
    }
}
