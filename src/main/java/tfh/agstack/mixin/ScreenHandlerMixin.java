package tfh.agstack.mixin;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.*;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfh.agstack.component.AggregatedStackComponent;
import tfh.agstack.component.ModDataComponents;
import tfh.agstack.config.ModConfig;
import tfh.agstack.resonance.ResonanceCalculator;
import tfh.agstack.util.AggregationHelper;
import tfh.agstack.util.DropFlag;
import tfh.agstack.util.FurnaceAggregatedSplitter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Mixin(ScreenHandler.class)
public abstract class ScreenHandlerMixin {

    @Shadow
    public abstract ItemStack getCursorStack();

    @Shadow
    public abstract void setCursorStack(ItemStack stack);

    @Shadow
    public abstract ItemStack quickMove(PlayerEntity player, int slot);

    @Unique
    private boolean justSplitAggregated = false;

    @Unique
    private int lastSplitSlot = -1;

    private static final Set<Class<?>> DISALLOWED_HANDLERS = Set.of(
            CraftingScreenHandler.class,
            BrewingStandScreenHandler.class,
            MerchantScreenHandler.class,
            GrindstoneScreenHandler.class,
            AnvilScreenHandler.class,
            SmithingScreenHandler.class,
            StonecutterScreenHandler.class,
            LoomScreenHandler.class,
            CartographyTableScreenHandler.class
    );

    private boolean isAllowedContainer(ScreenHandler handler) {
        for (Class<?> disallowed : DISALLOWED_HANDLERS) {
            if (disallowed.isInstance(handler)) {
                return false;
            }
        }
        return true;
    }

    private boolean isFurnaceHandler(ScreenHandler handler) {
        return handler instanceof AbstractFurnaceScreenHandler;
    }

    private boolean isFurnaceInputSlot(ScreenHandler handler, int slotIndex) {
        if (!isFurnaceHandler(handler)) return false;
        return slotIndex == 0;
    }

    private boolean isFurnaceFuelSlot(ScreenHandler handler, int slotIndex) {
        if (!isFurnaceHandler(handler)) return false;
        return slotIndex == 1;
    }

    private boolean isFurnaceOutputSlot(ScreenHandler handler, int slotIndex) {
        if (!isFurnaceHandler(handler)) return false;
        return slotIndex == 2;
    }

    @Inject(method = "internalOnSlotClick", at = @At("HEAD"), cancellable = true)
    private void onSlotClick(int slotIndex, int button, SlotActionType actionType,
                             PlayerEntity player, CallbackInfo ci) {
        ScreenHandler handler = (ScreenHandler) (Object) this;
        ModConfig config = ModConfig.get();

        // ========== 点击空白处丢弃聚合物品 ==========
        if (slotIndex == -1 && actionType == SlotActionType.PICKUP && button == 0) {
            ItemStack cursor = getCursorStack();
            if (!cursor.isEmpty()) {
                AggregatedStackComponent comp = cursor.get(ModDataComponents.AGGREGATED_STACK);
                if (comp != null && !comp.isEmpty()) {
                    if (comp.isFurnaceMode()) {
                        ci.cancel();
                        return;
                    }
                    ItemStack primary = comp.getPrimary().copy();
                    primary.setCount(1);

                    // 规则 X：取出前应用
                    ResonanceCalculator.applyRuleX(primary);

                    ItemStack newCursor = ItemStack.EMPTY;
                    ItemStack primaryOrig = comp.getPrimary();
                    if (primaryOrig.getCount() > 1) {
                        ItemStack newPrimary = primaryOrig.copy();
                        newPrimary.setCount(newPrimary.getCount() - 1);
                        // 同步规则 X 修改的耐久到新主物品
                        newPrimary.setDamage(primary.getDamage());
                        AggregatedStackComponent newComp = comp.withUpdatedPrimary(newPrimary);
                        newCursor = AggregatedStackComponent.createAggregatedStack(newComp);
                    } else {
                        AggregatedStackComponent newComp = comp.removeSubItem(comp.primaryIndex());
                        if (newComp != null && !newComp.isEmpty()) {
                            newCursor = AggregatedStackComponent.createAggregatedStack(newComp);
                        }
                    }
                    DropFlag.setSkipDropProcessing(true);
                    try {
                        player.dropItem(primary, true, false);
                    } finally {
                        DropFlag.clear();
                    }
                    setCursorStack(newCursor);
                    ci.cancel();
                    return;
                }
            }
        }

        if (slotIndex < 0 || slotIndex >= handler.slots.size()) return;

        Slot slot = handler.slots.get(slotIndex);
        ItemStack slotStack = slot.getStack();
        AggregatedStackComponent slotComp = slotStack.get(ModDataComponents.AGGREGATED_STACK);
        ItemStack cursor = getCursorStack();
        AggregatedStackComponent cursorComp = cursor.get(ModDataComponents.AGGREGATED_STACK);
        boolean isPlayerInventory = slot.inventory instanceof PlayerInventory;
        boolean allowed = isAllowedContainer(handler);

        // ==================== 熔炉槽位特殊处理 ====================

        if (isFurnaceOutputSlot(handler, slotIndex)) {
            if (slotComp != null && slotComp.isFurnaceMode()) {
                if (actionType == SlotActionType.PICKUP || actionType == SlotActionType.QUICK_MOVE) {
                    FurnaceAggregatedSplitter.splitAndGiveToPlayer(
                            slotComp, player, player.getInventory());
                    slot.setStack(ItemStack.EMPTY);
                    ci.cancel();
                    return;
                }
            }
            if (actionType == SlotActionType.PICKUP && !cursor.isEmpty()) {
                ci.cancel();
                return;
            }
            if (actionType == SlotActionType.QUICK_MOVE && !slotStack.isEmpty()) {
                return;
            }
            return;
        }

        if (isFurnaceFuelSlot(handler, slotIndex)) {
            if (cursorComp != null) {
                ci.cancel();
                return;
            }
            if (slotComp != null && actionType == SlotActionType.PICKUP && !cursor.isEmpty()) {
                ci.cancel();
                return;
            }
            return;
        }

        if (isFurnaceInputSlot(handler, slotIndex)) {
            if (cursorComp != null && cursorComp.isFurnaceMode()) {
                ci.cancel();
                return;
            }
            if (cursorComp != null && !cursorComp.isFurnaceMode()) {
                if (!isValidForFurnaceInput(cursorComp)) {
                    ci.cancel();
                    return;
                }
            }
        }

        if (cursorComp != null && cursorComp.isFurnaceMode()) {
            if (!isFurnaceOutputSlot(handler, slotIndex)) {
                ci.cancel();
                return;
            }
        }

        if (slotComp != null && !slotComp.isFurnaceMode() && isFurnaceOutputSlot(handler, slotIndex)) {
            ci.cancel();
            return;
        }

        // ==================== 原有逻辑 ====================

        // Shift + Q / 丢弃键：整组丢弃聚合槽
        if (actionType == SlotActionType.THROW && slotComp != null) {
            if (slotComp.isFurnaceMode()) {
                ci.cancel();
                return;
            }
            // 规则 X：整组丢弃时，对每个子物品应用规则 X
            AggregatedStackComponent updated = applyRuleXToAll(slotComp);
            ItemStack toDrop = AggregatedStackComponent.createAggregatedStack(updated);
            DropFlag.setSkipDropProcessing(true);
            try {
                player.dropItem(toDrop, true, false);
            } finally {
                DropFlag.clear();
            }
            slot.setStack(ItemStack.EMPTY);
            ci.cancel();
            return;
        }

        if (actionType == SlotActionType.QUICK_MOVE) {
            if (justSplitAggregated && slotIndex == lastSplitSlot) {
                justSplitAggregated = false;
                lastSplitSlot = -1;
                ci.cancel();
                return;
            }
            if (slotComp != null) {
                if (slotComp.isFurnaceMode()) {
                    ci.cancel();
                    return;
                }
                splitOneItemFromAggregated(slot, slotComp, player);
                justSplitAggregated = true;
                lastSplitSlot = slotIndex;
                ci.cancel();
                return;
            }
            return;
        }

        if (actionType == SlotActionType.PICKUP_ALL && button == 0 && !slotStack.isEmpty()) {
            handlePickupAll(slotIndex, player, handler);
            ci.cancel();
            return;
        }

        if (slotComp == null && slotStack.isEmpty() && !cursor.isEmpty()) {
            if (cursorComp != null) {
                slot.setStack(cursor.copy());
                setCursorStack(ItemStack.EMPTY);
                ci.cancel();
                return;
            }
        }

        if (!allowed && !isPlayerInventory) {
            if (cursorComp != null) {
                ci.cancel();
                return;
            }
            if (slotComp != null && !cursor.isEmpty() && cursorComp == null) {
                ci.cancel();
                return;
            }
        }

        // 拖拽创建聚合槽
        if (slotComp == null && !slotStack.isEmpty() && !cursor.isEmpty() &&
                AggregationHelper.canAggregate(cursor, slotStack) &&
                cursorComp == null &&
                actionType == SlotActionType.PICKUP && button == 0) {

            if (config.isBlacklisted(slotStack) || config.isBlacklisted(cursor)) {
                ci.cancel();
                return;
            }
            if (canMergeNormally(cursor, slotStack)) {
                return;
            }
            createAggregatedFromTwoStacks(slot, slotStack, cursor);
            ci.cancel();
            return;
        }

        if (slotComp != null) {
            if (slotComp.isFurnaceMode()) {
                ci.cancel();
                return;
            }

            if (actionType == SlotActionType.PICKUP && button == 0) {

                if (cursorComp != null && AggregationHelper.canAggregate(cursor, slotStack)) {
                    if (containsBlacklisted(cursorComp)) {
                        ci.cancel();
                        return;
                    }
                    mergeAggregatedStacks(slot, slotStack, slotComp, cursor, cursorComp);
                    ci.cancel();
                    return;
                }

                // 取出整个聚合槽到光标 → 应用规则 X 到每个子物品
                if (cursor.isEmpty()) {
                    AggregatedStackComponent updated = applyRuleXToAll(slotComp);
                    ItemStack extracted = AggregatedStackComponent.createAggregatedStack(updated);
                    setCursorStack(extracted);
                    slot.setStack(ItemStack.EMPTY);
                    ci.cancel();
                    return;
                }

                if (player.isSneaking() && cursorComp == null && AggregationHelper.canAggregate(cursor, slotStack)) {
                    if (slotComp.getSubItemCount() < config.maxSubItems && !config.isBlacklisted(cursor)) {
                        AggregatedStackComponent newComp = slotComp.addSubItem(cursor.copy());
                        ItemStack newSlotStack = AggregatedStackComponent.createAggregatedStack(newComp);
                        slot.setStack(newSlotStack);
                        setCursorStack(ItemStack.EMPTY);
                    }
                    ci.cancel();
                    return;
                }

                ItemStack temp = slotStack.copy();
                if (cursorComp != null) {
                    slot.setStack(cursor.copy());
                } else {
                    slot.setStack(cursor.copy());
                }
                setCursorStack(temp);
                ci.cancel();
                return;
            }

            if (actionType == SlotActionType.PICKUP && button == 1) {
                handleRightClick(slot, slotStack, slotComp, cursor);
                ci.cancel();
                return;
            }
        }
    }

    /**
     * 对聚合槽内所有子物品应用规则 X，返回更新后的组件。
     */
    @Unique
    private AggregatedStackComponent applyRuleXToAll(AggregatedStackComponent comp) {
        if (comp == null || comp.isEmpty()) return comp;
        List<ItemStack> newItems = new ArrayList<>(comp.subItems().size());
        for (ItemStack sub : comp.subItems()) {
            ItemStack copy = sub.copy();
            ResonanceCalculator.applyRuleX(copy);
            newItems.add(copy);
        }
        return new AggregatedStackComponent(newItems, comp.primaryIndex(), comp.furnaceMode());
    }

    @Unique
    private boolean isValidForFurnaceInput(AggregatedStackComponent comp) {
        List<ItemStack> subItems = comp.subItems();
        if (subItems.size() <= 1) return true;

        var firstItem = subItems.get(0).getItem();
        boolean sameId = true;
        for (int i = 1; i < subItems.size(); i++) {
            if (subItems.get(i).getItem() != firstItem) {
                sameId = false;
                break;
            }
        }
        if (sameId) return true;

        for (int i = 0; i < subItems.size(); i++) {
            for (int j = i + 1; j < subItems.size(); j++) {
                if (!AggregationHelper.canAggregate(subItems.get(i), subItems.get(j))) {
                    return false;
                }
            }
        }
        return true;
    }

    @Unique
    private boolean containsBlacklisted(AggregatedStackComponent comp) {
        ModConfig config = ModConfig.get();
        for (ItemStack sub : comp.subItems()) {
            if (config.isBlacklisted(sub)) return true;
        }
        return false;
    }

    @Unique
    private void handlePickupAll(int slotIndex, PlayerEntity player, ScreenHandler handler) {
        ModConfig config = ModConfig.get();
        Slot clickedSlot = handler.slots.get(slotIndex);
        ItemStack clickedStack = clickedSlot.getStack();
        if (clickedStack.isEmpty()) return;

        List<Slot> matchingSlots = new ArrayList<>();
        for (Slot slot : handler.slots) {
            ItemStack stack = slot.getStack();
            if (!stack.isEmpty() && AggregationHelper.canAggregate(stack, clickedStack) && !config.isBlacklisted(stack)) {
                matchingSlots.add(slot);
            }
        }
        if (matchingSlots.size() <= 1) return;

        List<ItemStack> allSubItems = new ArrayList<>();
        for (Slot slot : matchingSlots) {
            ItemStack stack = slot.getStack();
            AggregatedStackComponent otherComp = stack.get(ModDataComponents.AGGREGATED_STACK);
            if (otherComp != null) {
                allSubItems.addAll(otherComp.subItems());
            } else {
                allSubItems.add(stack.copy());
            }
            slot.setStack(ItemStack.EMPTY);
        }

        int maxSub = config.maxSubItems;
        List<AggregatedStackComponent> aggregates = new ArrayList<>();
        List<ItemStack> currentBatch = new ArrayList<>();
        for (ItemStack sub : allSubItems) {
            if (currentBatch.size() >= maxSub) {
                aggregates.add(new AggregatedStackComponent(new ArrayList<>(currentBatch), 0, false));
                currentBatch.clear();
            }
            currentBatch.add(sub.copy());
        }
        if (!currentBatch.isEmpty()) {
            aggregates.add(new AggregatedStackComponent(new ArrayList<>(currentBatch), 0, false));
        }

        List<Slot> slotsToFill = new ArrayList<>();
        slotsToFill.add(clickedSlot);
        for (Slot slot : matchingSlots) {
            if (slot != clickedSlot) slotsToFill.add(slot);
        }

        int fillIndex = 0;
        for (AggregatedStackComponent agg : aggregates) {
            ItemStack finalStack = AggregatedStackComponent.createAggregatedStack(agg);
            if (fillIndex < slotsToFill.size()) {
                slotsToFill.get(fillIndex).setStack(finalStack);
                fillIndex++;
            } else {
                player.getInventory().offerOrDrop(finalStack);
            }
        }
    }

    @Unique
    private void mergeAggregatedStacks(Slot slot, ItemStack slotStack,
                                       AggregatedStackComponent targetComp,
                                       ItemStack cursorStack,
                                       AggregatedStackComponent sourceComp) {
        ModConfig config = ModConfig.get();
        int maxItems = config.maxSubItems;
        int currentCount = targetComp.getSubItemCount();
        int available = maxItems - currentCount;

        if (available <= 0) {
            slot.setStack(cursorStack.copy());
            setCursorStack(slotStack.copy());
            return;
        }

        List<ItemStack> sourceItems = new ArrayList<>(sourceComp.subItems());
        List<ItemStack> newTargetItems = new ArrayList<>(targetComp.subItems());
        int added = 0;

        for (ItemStack sub : sourceItems) {
            if (added >= available) break;
            if (config.isBlacklisted(sub)) continue;
            newTargetItems.add(sub.copy());
            added++;
        }

        AggregatedStackComponent newTargetComp = new AggregatedStackComponent(
                newTargetItems,
                targetComp.primaryIndex(),
                false
        );
        ItemStack newSlotStack = AggregatedStackComponent.createAggregatedStack(newTargetComp);
        slot.setStack(newSlotStack);

        if (added >= sourceItems.size()) {
            setCursorStack(ItemStack.EMPTY);
        } else {
            List<ItemStack> remaining = sourceItems.subList(added, sourceItems.size());
            int newPrimary = sourceComp.primaryIndex() - added;
            if (newPrimary < 0) newPrimary = 0;
            AggregatedStackComponent newSourceComp = new AggregatedStackComponent(
                    new ArrayList<>(remaining),
                    newPrimary,
                    false
            );
            ItemStack newCursor = AggregatedStackComponent.createAggregatedStack(newSourceComp);
            setCursorStack(newCursor);
        }
    }

    @Unique
    private void splitOneItemFromAggregated(Slot slot, AggregatedStackComponent comp, PlayerEntity player) {
        ItemStack primary = comp.getPrimary().copy();

        // 规则 X：从聚合槽中取出单个物品
        ResonanceCalculator.applyRuleX(primary);

        ItemStack splitItem;
        if (primary.getCount() > 1) {
            splitItem = primary.copy();
            splitItem.setCount(1);
            splitItem.remove(ModDataComponents.AGGREGATED_STACK);
            primary.setCount(primary.getCount() - 1);
            AggregatedStackComponent newComp = comp.withUpdatedPrimary(primary);
            ItemStack newSlotStack = AggregatedStackComponent.createAggregatedStack(newComp);
            slot.setStack(newSlotStack);
        } else {
            splitItem = primary.copy();
            splitItem.remove(ModDataComponents.AGGREGATED_STACK);
            AggregatedStackComponent newComp = comp.removeSubItem(comp.primaryIndex());
            if (newComp == null || newComp.subItems().isEmpty()) {
                slot.setStack(ItemStack.EMPTY);
            } else {
                ItemStack newSlotStack = AggregatedStackComponent.createAggregatedStack(newComp);
                slot.setStack(newSlotStack);
            }
        }
        PlayerInventory inv = player.getInventory();
        if (!inv.insertStack(splitItem)) {
            player.dropItem(splitItem, false);
        }
    }

    @Unique
    private boolean canMergeNormally(ItemStack a, ItemStack b) {
        if (!ItemStack.areItemsAndComponentsEqual(a, b)) return false;
        int total = a.getCount() + b.getCount();
        return total <= a.getMaxCount();
    }

    @Unique
    private void createAggregatedFromTwoStacks(Slot slot, ItemStack slotStack, ItemStack cursorStack) {
        AggregatedStackComponent newComp = new AggregatedStackComponent(
                List.of(cursorStack.copy(), slotStack.copy()), 0, false);
        ItemStack aggregated = AggregatedStackComponent.createAggregatedStack(newComp);
        slot.setStack(aggregated);
        setCursorStack(ItemStack.EMPTY);
    }

    @Unique
    private void handleRightClick(Slot slot, ItemStack slotStack,
                                  AggregatedStackComponent comp, ItemStack cursorStack) {
        ModConfig config = ModConfig.get();
        if (cursorStack.isEmpty()) {
            ItemStack primary = comp.getPrimary().copy();

            // 规则 X：右键取出
            ResonanceCalculator.applyRuleX(primary);

            if (primary.getMaxCount() > 1) {
                int half = (int) Math.ceil(primary.getCount() / 2.0);
                ItemStack halfStack = primary.copy();
                halfStack.setCount(half);
                setCursorStack(halfStack);
                primary.setCount(primary.getCount() - half);
                if (primary.getCount() <= 0) {
                    AggregatedStackComponent newComp = comp.removeSubItem(comp.primaryIndex());
                    if (newComp == null || newComp.subItems().isEmpty()) {
                        slot.setStack(ItemStack.EMPTY);
                    } else {
                        ItemStack newSlotStack = AggregatedStackComponent.createAggregatedStack(newComp);
                        slot.setStack(newSlotStack);
                    }
                } else {
                    AggregatedStackComponent newComp = comp.withUpdatedPrimary(primary);
                    ItemStack newSlotStack = AggregatedStackComponent.createAggregatedStack(newComp);
                    slot.setStack(newSlotStack);
                }
            } else {
                setCursorStack(primary);
                AggregatedStackComponent newComp = comp.removeSubItem(comp.primaryIndex());
                if (newComp == null || newComp.subItems().isEmpty()) {
                    slot.setStack(ItemStack.EMPTY);
                } else {
                    ItemStack newSlotStack = AggregatedStackComponent.createAggregatedStack(newComp);
                    slot.setStack(newSlotStack);
                }
            }
        } else {
            if (AggregationHelper.canAggregate(cursorStack, slotStack) &&
                    cursorStack.get(ModDataComponents.AGGREGATED_STACK) == null &&
                    !config.isBlacklisted(cursorStack)) {
                if (comp.getSubItemCount() < config.maxSubItems) {
                    ItemStack toAdd = cursorStack.copy();
                    toAdd.setCount(1);
                    AggregatedStackComponent newComp = comp.addSubItem(toAdd);
                    ItemStack newSlotStack = AggregatedStackComponent.createAggregatedStack(newComp);
                    slot.setStack(newSlotStack);
                    cursorStack.decrement(1);
                    if (cursorStack.isEmpty()) {
                        setCursorStack(ItemStack.EMPTY);
                    } else {
                        setCursorStack(cursorStack);
                    }
                }
            }
        }
    }
}