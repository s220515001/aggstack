package tfh.agstack.mixin;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.projectile.TridentEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfh.agstack.component.ModDataComponents;

@Mixin(TridentEntity.class)
public class TridentEntityMixin {

    @Inject(method = "<init>(Lnet/minecraft/world/World;Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;)V",
            at = @At("TAIL"))
    private void onConstruct(World world, LivingEntity owner, ItemStack stack, CallbackInfo ci) {
        // 清除聚合组件，避免投掷物携带全部子物品
        stack.remove(ModDataComponents.AGGREGATED_STACK);
    }
}