package tfh.agstack.mixin;

import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 通过 Accessor 接口访问 AbstractFurnaceBlockEntity 的私有字段和 protected 方法。
 * 字段名依据 Yarn 1.21.1 映射：burnTime / cookTime。
 */
@Mixin(AbstractFurnaceBlockEntity.class)
public interface AbstractFurnaceBlockEntityAccessor {

    @Accessor("burnTime")
    int agstack_getBurnTime();

    @Accessor("burnTime")
    void agstack_setBurnTime(int value);

    @Accessor("cookTime")
    int agstack_getCookingTime();

    @Accessor("cookTime")
    void agstack_setCookingTime(int value);

    @Invoker("getFuelTime")
    int agstack_invokeGetFuelTime(ItemStack fuel);
}