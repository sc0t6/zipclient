package lol.zipclient.mixin;

import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "net.minecraft.world.level.block.RedStoneWireBlock")
public abstract class WireMixin {
    @Unique
    private static final Direction[] ZIPCLIENT_DIRECTIONS = Direction.values();

    @Redirect(method = {"checkCornerChangeAt", "updatePowerStrength", "onRemove", "affectNeighborsAfterRemoval"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/core/Direction;values()[Lnet/minecraft/core/Direction;"), require = 0)
    private Direction[] zipclient$directions() {
        return ZIPCLIENT_DIRECTIONS;
    }
}
