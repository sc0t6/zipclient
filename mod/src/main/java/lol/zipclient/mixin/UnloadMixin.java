package lol.zipclient.mixin;

import java.util.Queue;
import lol.zipclient.Perf;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkMap.class)
public abstract class UnloadMixin {
    @Unique
    private int zipclient$left;

    @Inject(method = "processUnloads", at = @At("HEAD"), require = 0)
    private void zipclient$start(CallbackInfo ci) {
        zipclient$left = Perf.unloadLimit();
    }

    @Redirect(method = "processUnloads", at = @At(value = "INVOKE", target = "Ljava/util/Queue;poll()Ljava/lang/Object;"), require = 0)
    private Object zipclient$next(Queue<?> queue) {
        if (zipclient$left <= 0 && queue.size() <= 2000) return null;
        zipclient$left--;
        return queue.poll();
    }
}
