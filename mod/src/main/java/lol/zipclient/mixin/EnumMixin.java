package lol.zipclient.mixin;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LivingEntity.class)
public abstract class EnumMixin {
    @Unique
    private static final EquipmentSlot[] ZIPCLIENT_SLOTS = EquipmentSlot.values();
    @Unique
    private static final InteractionHand[] ZIPCLIENT_HANDS = InteractionHand.values();

    @Redirect(method = {"collectEquipmentChanges", "checkTotemDeathProtection"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EquipmentSlot;values()[Lnet/minecraft/world/entity/EquipmentSlot;"), require = 0)
    private EquipmentSlot[] zipclient$slots() {
        return ZIPCLIENT_SLOTS;
    }

    @Redirect(method = {"collectEquipmentChanges", "checkTotemDeathProtection"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/InteractionHand;values()[Lnet/minecraft/world/InteractionHand;"), require = 0)
    private InteractionHand[] zipclient$hands() {
        return ZIPCLIENT_HANDS;
    }
}
