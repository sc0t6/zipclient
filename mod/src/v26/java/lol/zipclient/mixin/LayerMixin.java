package lol.zipclient.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LevelRenderer.class)
public abstract class LayerMixin {
    @Unique
    private static ChunkSectionLayer[] zipclient$cached;

    @Redirect(method = {"prepareChunkRenders", "prepareChunkRendersIndirect", "extractSectionDrawGroups"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;values()[Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;"), require = 0)
    private ChunkSectionLayer[] zipclient$layers() {
        ChunkSectionLayer[] layers = zipclient$cached;
        if (layers == null) zipclient$cached = layers = ChunkSectionLayer.values();
        return layers;
    }
}
