package tfh.agstack.mixin;

import net.minecraft.component.ComponentMap;
import net.minecraft.component.ComponentType;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.component.type.ToolComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import tfh.agstack.component.AggregatedStackComponent;
import tfh.agstack.component.ModDataComponents;
import tfh.agstack.resonance.ResonanceCalculator;
import tfh.agstack.resonance.ResonanceCategory;
import tfh.agstack.util.FurnaceContext;

import java.util.ArrayList;
import java.util.List;

@Mixin(ItemStack.class)
public abstract class ItemStackMixin {

    @Shadow public abstract int getCount();
    @Shadow public abstract void setCount(int count);
    @Shadow public abstract ItemStack copy();

    @Unique
    private static final ThreadLocal<Boolean> processing = ThreadLocal.withInitial(() -> false);

    @Unique
    private AggregatedStackComponent agstack$lastComp;

    @Unique
    private ComponentMap agstack$cachedComponents;

    // ==================== 合并组件构建 ====================

    @Unique
    private ComponentMap agstack$buildMergedComponents(ComponentMap original) {
        if (original == null) return null;

        AggregatedStackComponent comp = original.get(ModDataComponents.AGGREGATED_STACK);
        if (comp == null || comp.isEmpty()) {
            return null;
        }

        if (!ResonanceCalculator.shouldTriggerResonance(comp)) {
            agstack$lastComp = null;
            agstack$cachedComponents = null;
            return null;
        }

        List<ItemStack> effective = ResonanceCalculator.getEffectiveItems(comp);
        if (effective.isEmpty()) {
            agstack$lastComp = null;
            agstack$cachedComponents = null;
            return null;
        }

        if (comp == agstack$lastComp && agstack$cachedComponents != null) {
            return agstack$cachedComponents;
        }

        ComponentMap.Builder builder = ComponentMap.builder();
        builder.addAll(original);
        boolean changed = false;



        // 1) 附魔合并
        ItemEnchantmentsComponent mergedEnch =
                ResonanceCalculator.buildMergedEnchantments(effective, comp);
        if (mergedEnch != null) {
            builder.add(DataComponentTypes.ENCHANTMENTS, mergedEnch);
            changed = true;
        }

        // 2) 属性合并
        AttributeModifiersComponent originalAttrs = original.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        AttributeModifiersComponent mergedAttrs =
                ResonanceCalculator.buildResonanceAttributeModifiers(effective, comp, originalAttrs);
        if (mergedAttrs != null) {
            builder.add(DataComponentTypes.ATTRIBUTE_MODIFIERS, mergedAttrs);
            changed = true;
        }

        // 3) 工具合并
        ToolComponent originalTool = original.get(DataComponentTypes.TOOL);
        ToolComponent mergedTool = ResonanceCalculator.mergeToolComponents(originalTool, effective);
        if (mergedTool != null && !mergedTool.equals(originalTool)) {
            builder.add(DataComponentTypes.TOOL, mergedTool);
            changed = true;
        }

        if (!changed) {
            agstack$lastComp = null;
            agstack$cachedComponents = null;
            return null;
        }

        ComponentMap newMap = builder.build();
        agstack$cachedComponents = newMap;
        agstack$lastComp = comp;
        return newMap;
    }

    // ==================== getComponents 注入 ====================

    @Inject(method = "getComponents", at = @At("RETURN"), cancellable = true)
    private void onGetComponents(CallbackInfoReturnable<ComponentMap> cir) {
        ComponentMap original = cir.getReturnValue();
        ComponentMap merged = agstack$buildMergedComponents(original);
        if (merged != null) {
            cir.setReturnValue(merged);
        }
    }

    // ==================== @Redirect 重定向 get 调用 ====================

    @Redirect(
            method = "*",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/item/ItemStack;get(Lnet/minecraft/component/ComponentType;)Ljava/lang/Object;"
            )
    )
    private Object agstack$redirectGet(ItemStack instance, ComponentType<?> type) {
        Object original = instance.get(type);

        if (type != DataComponentTypes.ATTRIBUTE_MODIFIERS
                && type != DataComponentTypes.ENCHANTMENTS
                && type != DataComponentTypes.TOOL) {
            return original;
        }

        ComponentMap merged = instance.getComponents();
        if (merged != null) {
            Object mergedValue = merged.get(type);
            if (mergedValue != null) {
                return mergedValue;
            }
        }
        return original;
    }

    // ==================== setCount 拦截 ====================

    @Inject(method = "setCount", at = @At("HEAD"), cancellable = true)
    private void onSetCount(int newCount, CallbackInfo ci) {
        if (processing.get()) return;
        ItemStack self = (ItemStack)(Object)this;
        AggregatedStackComponent comp = self.get(ModDataComponents.AGGREGATED_STACK);
        if (comp == null || comp.isEmpty()) return;

        int oldCount = getCount();

        if (FurnaceContext.isFurnaceConsumption() && newCount == 0) {
            ci.cancel();
            processing.set(true);
            try {
                ItemStack primary = comp.getPrimary().copy();
                int primaryCount = primary.getCount();
                if (primaryCount <= 1) {
                    AggregatedStackComponent newComp = comp.removeSubItem(comp.primaryIndex());
                    if (newComp == null || newComp.subItems().isEmpty()) {
                        self.remove(ModDataComponents.AGGREGATED_STACK);
                        self.setCount(0);
                    } else {
                        ItemStack newStack = AggregatedStackComponent.createAggregatedStack(newComp);
                        self.remove(ModDataComponents.AGGREGATED_STACK);
                        self.setCount(0);
                        self.applyComponentsFrom(newStack.getComponents());
                        self.setCount(1);
                    }
                } else {
                    primary.setCount(primaryCount - 1);
                    AggregatedStackComponent newComp = comp.withUpdatedPrimary(primary);
                    self.set(ModDataComponents.AGGREGATED_STACK, newComp);
                    self.setCount(1);
                }
            } finally {
                processing.set(false);
            }
            return;
        }

        if (newCount == 0) {
            self.remove(ModDataComponents.AGGREGATED_STACK);
            return;
        }

        if (newCount != 0 && newCount != 1) {
            if (newCount < oldCount && newCount == 0) {
                // 允许
            } else {
                ci.cancel();
                return;
            }
        }

        if (newCount < oldCount) {
            ci.cancel();
            processing.set(true);
            try {
                int consumed = oldCount - newCount;
                ItemStack primary = comp.getPrimary().copy();
                int primaryCount = primary.getCount();
                if (primaryCount <= consumed) {
                    AggregatedStackComponent newComp = comp.removeSubItem(comp.primaryIndex());
                    if (newComp == null || newComp.subItems().isEmpty()) {
                        self.setCount(0);
                    } else {
                        self.set(ModDataComponents.AGGREGATED_STACK, newComp);
                        newComp.applyToItemStack(self);
                        self.setCount(1);
                    }
                } else {
                    primary.setCount(primaryCount - consumed);
                    AggregatedStackComponent newComp = comp.withUpdatedPrimary(primary);
                    self.set(ModDataComponents.AGGREGATED_STACK, newComp);
                    newComp.applyToItemStack(self);
                    self.setCount(1);
                }
            } finally {
                processing.set(false);
            }
        }
    }

    // ==================== damage 拦截 ====================

    @Inject(method = "damage(ILnet/minecraft/entity/LivingEntity;Lnet/minecraft/entity/EquipmentSlot;)V",
            at = @At("HEAD"), cancellable = true)
    private void onDamage(int amount, LivingEntity livingEntity, EquipmentSlot slot, CallbackInfo ci) {
        if (processing.get()) return;
        ItemStack self = (ItemStack)(Object)this;
        AggregatedStackComponent comp = self.get(ModDataComponents.AGGREGATED_STACK);
        if (comp == null || comp.isEmpty()) return;

        if (ResonanceCalculator.shouldTriggerResonance(comp)) {
            ResonanceCategory category = determineResonanceCategory(slot, comp, livingEntity);
            if (category != null) {
                processing.set(true);
                try {
                    ResonanceCalculator.applySimultaneousDurabilityLoss(comp, category, livingEntity);

                    List<ItemStack> surviving = new ArrayList<>();
                    for (ItemStack sub : comp.subItems()) {
                        if (sub.isDamageable() && sub.getDamage() >= sub.getMaxDamage()) {
                            continue;
                        }
                        surviving.add(sub);
                    }

                    if (surviving.isEmpty()) {
                        self.setCount(0);
                    } else {
                        int newPrimary = Math.min(comp.primaryIndex(), surviving.size() - 1);
                        if (newPrimary < 0) newPrimary = 0;

                        List<ItemStack> syncedItems = new ArrayList<>(surviving.size());
                        for (ItemStack s : surviving) {
                            syncedItems.add(s.copy());
                        }

                        AggregatedStackComponent refreshed = new AggregatedStackComponent(
                                syncedItems, newPrimary, comp.furnaceMode());
                        self.set(ModDataComponents.AGGREGATED_STACK, refreshed);
                        refreshed.applyToItemStack(self);

                        agstack$lastComp = null;
                        agstack$cachedComponents = null;
                    }
                } finally {
                    processing.set(false);
                }
                ci.cancel();
                return;
            }
        }

        processing.set(true);
        try {
            ItemStack primary = comp.getPrimary().copy();
            primary.damage(amount, livingEntity, slot);
            if (primary.getDamage() >= primary.getMaxDamage()) {
                AggregatedStackComponent newComp = comp.removeSubItem(comp.primaryIndex());
                if (newComp == null || newComp.subItems().isEmpty()) {
                    self.setCount(0);
                } else {
                    self.set(ModDataComponents.AGGREGATED_STACK, newComp);
                    newComp.applyToItemStack(self);
                }
            } else {
                self.set(ModDataComponents.AGGREGATED_STACK, comp.withUpdatedPrimary(primary));
                comp.applyToItemStack(self);
            }
        } finally {
            processing.set(false);
        }
        ci.cancel();
    }

    @Unique
    private static ResonanceCategory determineResonanceCategory(EquipmentSlot slot,
                                                                AggregatedStackComponent comp,
                                                                LivingEntity holder) {
        if (slot == null) {
            return ResonanceCategory.of(comp.getPrimary());
        }
        switch (slot) {
            case HEAD, LEGS, FEET -> { return ResonanceCategory.ARMOR; }
            case CHEST -> {
                ResonanceCategory prim = ResonanceCategory.of(comp.getPrimary());
                return prim == ResonanceCategory.ELYTRA ? ResonanceCategory.ELYTRA : ResonanceCategory.ARMOR;
            }
            case OFFHAND -> { return ResonanceCategory.SHIELD; }
            case MAINHAND -> { return ResonanceCategory.of(comp.getPrimary()); }
            default -> { return ResonanceCategory.of(comp.getPrimary()); }
        }
    }

    // ==================== finishUsing 拦截 ====================

    @Inject(method = "finishUsing", at = @At("HEAD"), cancellable = true)
    private void onFinishUsing(World world, LivingEntity user, CallbackInfoReturnable<ItemStack> cir) {
        if (processing.get()) return;
        ItemStack self = (ItemStack)(Object)this;
        AggregatedStackComponent comp = self.get(ModDataComponents.AGGREGATED_STACK);
        if (comp == null || comp.isEmpty()) return;

        processing.set(true);
        try {
            ItemStack primary = comp.getPrimary().copy();
            ResonanceCalculator.applyRuleX(primary);
            ItemStack usedResult = primary.finishUsing(world, user);

            if (ItemStack.areItemsAndComponentsEqual(primary, usedResult)) {
                int oldCount = primary.getCount();
                int newCount = usedResult.getCount();
                if (newCount < oldCount) {
                    int consumed = oldCount - newCount;
                    reducePrimaryByCount(comp, self, consumed);
                } else if (primary.getDamage() != comp.getPrimary().getDamage()) {
                    AggregatedStackComponent newComp = comp.withUpdatedPrimary(primary);
                    self.set(ModDataComponents.AGGREGATED_STACK, newComp);
                    newComp.applyToItemStack(self);
                    agstack$lastComp = null;
                    agstack$cachedComponents = null;
                }
            } else {
                AggregatedStackComponent newComp = comp.removeSubItem(comp.primaryIndex());
                if (!usedResult.isEmpty()) {
                    if (user instanceof PlayerEntity player) {
                        player.getInventory().offerOrDrop(usedResult);
                    } else {
                        user.dropStack(usedResult);
                    }
                }
                if (newComp == null || newComp.subItems().isEmpty()) {
                    self.setCount(0);
                    cir.setReturnValue(ItemStack.EMPTY);
                } else {
                    self.set(ModDataComponents.AGGREGATED_STACK, newComp);
                    newComp.applyToItemStack(self);
                    self.setCount(1);
                    cir.setReturnValue(self);
                }
                agstack$lastComp = null;
                agstack$cachedComponents = null;
                cir.cancel();
                return;
            }

            if (self.isEmpty()) {
                cir.setReturnValue(ItemStack.EMPTY);
            } else {
                cir.setReturnValue(self);
            }
            cir.cancel();
        } finally {
            processing.set(false);
        }
    }

    @Unique
    private void reducePrimaryByCount(AggregatedStackComponent comp, ItemStack self, int amount) {
        ItemStack primary = comp.getPrimary().copy();
        int newCount = primary.getCount() - amount;
        if (newCount <= 0) {
            AggregatedStackComponent newComp = comp.removeSubItem(comp.primaryIndex());
            if (newComp == null || newComp.subItems().isEmpty()) {
                self.setCount(0);
            } else {
                self.set(ModDataComponents.AGGREGATED_STACK, newComp);
                newComp.applyToItemStack(self);
                self.setCount(1);
            }
        } else {
            primary.setCount(newCount);
            AggregatedStackComponent newComp = comp.withUpdatedPrimary(primary);
            self.set(ModDataComponents.AGGREGATED_STACK, newComp);
            newComp.applyToItemStack(self);
        }
        agstack$lastComp = null;
        agstack$cachedComponents = null;
    }
}