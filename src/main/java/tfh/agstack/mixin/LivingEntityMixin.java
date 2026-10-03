package tfh.agstack.mixin;

import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 属性合并已通过 ItemStackMixin 的 ATTRIBUTE_MODIFIERS 组件完成，
 * 原版 LivingEntity.getAttributeValue 会自动读取装备物品的修饰符，
 * 此处不再做运行时补正，避免与组件合并产生双重叠加。
 *
 * 如果以后改为「运行时补正」路线，请把 ItemStackMixin 里的属性合并注释掉，
 * 再恢复本类中的 @ModifyReturnValue 逻辑。
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    // 故意留空
}