package tfh.agstack.mixin;

import net.minecraft.block.AbstractFurnaceBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.recipe.AbstractCookingRecipe;
import net.minecraft.recipe.RecipeEntry;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.SmeltingRecipe;
import net.minecraft.recipe.input.SingleStackRecipeInput;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfh.agstack.component.AggregatedStackComponent;
import tfh.agstack.component.ModDataComponents;
import tfh.agstack.util.AggregationHelper;
import tfh.agstack.util.FurnaceContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Mixin(AbstractFurnaceBlockEntity.class)
public abstract class AbstractFurnaceBlockEntityMixin {

    @Unique
    private static final int AGSTACK_INPUT_SLOT = 0;
    @Unique
    private static final int AGSTACK_FUEL_SLOT = 1;
    @Unique
    private static final int AGSTACK_OUTPUT_SLOT = 2;

    @Inject(
            method = "tick(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;Lnet/minecraft/block/entity/AbstractFurnaceBlockEntity;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private static void agstack_tick(World world, BlockPos pos, BlockState state,
                                     AbstractFurnaceBlockEntity blockEntity, CallbackInfo ci) {
        if (!(world instanceof ServerWorld serverWorld)) return;

        ItemStack inputStack = blockEntity.getStack(AGSTACK_INPUT_SLOT);
        AggregatedStackComponent inputComp = inputStack.get(ModDataComponents.AGGREGATED_STACK);

        if (inputComp == null || inputComp.isEmpty()) return;
        if (inputComp.isFurnaceMode()) return;

        ci.cancel();
        agstack_performTick(serverWorld, pos, state, blockEntity, inputComp);
    }

    // ==================== 自定义熔炉 tick 主逻辑 ====================

    @Unique
    private static void agstack_performTick(ServerWorld world, BlockPos pos, BlockState state,
                                            AbstractFurnaceBlockEntity blockEntity,
                                            AggregatedStackComponent inputComp) {
        AbstractFurnaceBlockEntityAccessor accessor = (AbstractFurnaceBlockEntityAccessor) blockEntity;

        int burnTime = accessor.agstack_getBurnTime();
        boolean wasBurning = burnTime > 0;
        boolean dirty = false;

        if (wasBurning) {
            burnTime--;
            accessor.agstack_setBurnTime(burnTime);
            dirty = true;
        }

        ItemStack fuelStack = blockEntity.getStack(AGSTACK_FUEL_SLOT);
        boolean hasFuel = !fuelStack.isEmpty();

        ItemStack primary = inputComp.getPrimary();
        if (primary.isEmpty()) {
            blockEntity.setStack(AGSTACK_INPUT_SLOT, ItemStack.EMPTY);
            agstack_updateLitState(world, pos, state, blockEntity, wasBurning, burnTime > 0);
            return;
        }

        SingleStackRecipeInput recipeInput = new SingleStackRecipeInput(primary);
        Optional<RecipeEntry<SmeltingRecipe>> recipeOpt = world.getRecipeManager()
                .<SingleStackRecipeInput, SmeltingRecipe>getFirstMatch(
                        RecipeType.SMELTING, recipeInput, world);

        RecipeEntry<SmeltingRecipe> recipe = recipeOpt.orElse(null);
        ItemStack result = recipe != null
                ? recipe.value().getResult(world.getRegistryManager()).copy()
                : ItemStack.EMPTY;

        boolean sameId = agstack_isSameIdAggregation(inputComp);

        // 尝试点燃新燃料
        if (burnTime <= 0 && hasFuel && recipe != null && !result.isEmpty()) {
            if (agstack_canOutputAccept(blockEntity, result, sameId)) {
                int fuelTime = accessor.agstack_invokeGetFuelTime(fuelStack);
                if (fuelTime > 0) {
                    burnTime = fuelTime;
                    accessor.agstack_setBurnTime(burnTime);

                    fuelStack.decrement(1);
                    if (fuelStack.isEmpty()) {
                        blockEntity.setStack(AGSTACK_FUEL_SLOT, ItemStack.EMPTY);
                    } else {
                        blockEntity.setStack(AGSTACK_FUEL_SLOT, fuelStack);
                    }
                    dirty = true;
                }
            }
        }

        // 推进烹饪进度
        if (burnTime > 0 && recipe != null && !result.isEmpty()) {
            if (agstack_canOutputAccept(blockEntity, result, sameId)) {
                int cookingTime = accessor.agstack_getCookingTime() + 1;
                int cookTotal = recipe.value() instanceof AbstractCookingRecipe cooking
                        ? cooking.getCookingTime()
                        : 200;

                if (cookingTime >= cookTotal) {
                    accessor.agstack_setCookingTime(0);
                    agstack_consumePrimary(blockEntity, inputComp);

                    if (sameId) {
                        agstack_handleSameIdOutput(world, blockEntity, result);
                    } else {
                        agstack_handleDifferentIdOutput(world, blockEntity, result);
                    }
                } else {
                    accessor.agstack_setCookingTime(cookingTime);
                }
                dirty = true;
            } else {
                accessor.agstack_setCookingTime(0);
            }
        } else {
            accessor.agstack_setCookingTime(0);
        }

        agstack_updateLitState(world, pos, state, blockEntity, wasBurning, burnTime > 0);

        if (dirty) {
            blockEntity.markDirty();
        }
    }

    @Unique
    private static void agstack_updateLitState(ServerWorld world, BlockPos pos, BlockState state,
                                               AbstractFurnaceBlockEntity blockEntity,
                                               boolean wasBurning, boolean isBurning) {
        if (wasBurning != isBurning) {
            BlockState newState = state.with(AbstractFurnaceBlock.LIT, isBurning);
            world.setBlockState(pos, newState, 3);
            blockEntity.markDirty();
        }
    }

    // ==================== 主物品消耗 ====================

    @Unique
    private static void agstack_consumePrimary(AbstractFurnaceBlockEntity blockEntity,
                                               AggregatedStackComponent comp) {
        ItemStack inputStack = blockEntity.getStack(AGSTACK_INPUT_SLOT);
        if (inputStack.isEmpty()) return;

        FurnaceContext.setFurnaceConsumption(true);
        try {
            inputStack.setCount(0);
        } finally {
            FurnaceContext.clear();
        }

        ItemStack after = blockEntity.getStack(AGSTACK_INPUT_SLOT);
        if (after.isEmpty()) {
            blockEntity.setStack(AGSTACK_INPUT_SLOT, ItemStack.EMPTY);
        } else {
            AggregatedStackComponent newComp = after.get(ModDataComponents.AGGREGATED_STACK);
            if (newComp != null && !newComp.isEmpty()) {
                ItemStack updated = AggregatedStackComponent.createAggregatedStack(newComp);
                blockEntity.setStack(AGSTACK_INPUT_SLOT, updated);
            }
        }
    }

    // ==================== 情况 A / B 判断 ====================

    @Unique
    private static boolean agstack_isSameIdAggregation(AggregatedStackComponent comp) {
        if (comp.subItems().size() <= 1) return true;
        var firstItem = comp.subItems().get(0).getItem();
        for (int i = 1; i < comp.subItems().size(); i++) {
            if (comp.subItems().get(i).getItem() != firstItem) {
                return false;
            }
        }
        return true;
    }

    // ==================== 输出槽接受判定 ====================

    /**
     * 输入槽是聚合槽 → 放弃原版的"输出槽无法接收则阻止熔炼"检查。
     * 熔炼始终允许进行；产物无法进入输出槽时掉落，否则进入输出槽。
     */
    @Unique
    private static boolean agstack_canOutputAccept(AbstractFurnaceBlockEntity blockEntity,
                                                   ItemStack result,
                                                   boolean sameId) {
        return true;
    }

    // ==================== 输出处理 ====================

    /**
     * 情况 A（同 ID 聚合槽）的产物处理。
     *
     * 优先：若输出槽是熔炉聚合槽 → 直接聚合（无上限）。
     * 否则按原需求：
     *   - 产物可堆叠 → 尝试堆叠到输出槽
     *   - 产物不可堆叠且可聚合 → 普通聚合槽
     *   - 均不可 → 掉落到熔炉上方
     */
    @Unique
    private static void agstack_handleSameIdOutput(ServerWorld world,
                                                   AbstractFurnaceBlockEntity blockEntity,
                                                   ItemStack result) {
        ItemStack outputStack = blockEntity.getStack(AGSTACK_OUTPUT_SLOT);

        // 【优先】输出槽是熔炉聚合槽 → 直接聚合
        if (!outputStack.isEmpty()) {
            AggregatedStackComponent outputComp = outputStack.get(ModDataComponents.AGGREGATED_STACK);
            if (outputComp != null && outputComp.isFurnaceMode()) {
                AggregatedStackComponent newComp = outputComp.addSubItem(result);
                blockEntity.setStack(AGSTACK_OUTPUT_SLOT,
                        AggregatedStackComponent.createAggregatedStack(newComp));
                return;
            }
        }

        if (result.isStackable()) {
            // 产物可堆叠 → 堆叠到输出槽
            if (outputStack.isEmpty()) {
                blockEntity.setStack(AGSTACK_OUTPUT_SLOT, result.copy());
            } else if (ItemStack.areItemsAndComponentsEqual(outputStack, result)
                    && outputStack.getCount() < outputStack.getMaxCount()) {
                outputStack.increment(1);
                blockEntity.setStack(AGSTACK_OUTPUT_SLOT, outputStack);
            } else {
                agstack_dropAboveFurnace(world, blockEntity, result);
            }
            return;
        }

        // 产物不可堆叠
        if (outputStack.isEmpty()) {
            List<ItemStack> products = new ArrayList<>();
            products.add(result.copy());
            AggregatedStackComponent newComp = new AggregatedStackComponent(products, 0, false);
            blockEntity.setStack(AGSTACK_OUTPUT_SLOT,
                    AggregatedStackComponent.createAggregatedStack(newComp));
            return;
        }

        AggregatedStackComponent outputComp = outputStack.get(ModDataComponents.AGGREGATED_STACK);
        if (outputComp != null && !outputComp.isFurnaceMode()) {
            if (AggregationHelper.canAggregate(outputComp.getPrimary(), result)) {
                AggregatedStackComponent newComp = outputComp.addSubItem(result);
                blockEntity.setStack(AGSTACK_OUTPUT_SLOT,
                        AggregatedStackComponent.createAggregatedStack(newComp));
            } else {
                agstack_dropAboveFurnace(world, blockEntity, result);
            }
        } else if (AggregationHelper.canAggregate(outputStack, result)) {
            List<ItemStack> products = new ArrayList<>();
            products.add(outputStack.copy());
            products.add(result.copy());
            AggregatedStackComponent newComp = new AggregatedStackComponent(products, 0, false);
            blockEntity.setStack(AGSTACK_OUTPUT_SLOT,
                    AggregatedStackComponent.createAggregatedStack(newComp));
        } else {
            agstack_dropAboveFurnace(world, blockEntity, result);
        }
    }

    /**
     * 情况 B（跨 ID 聚合槽）的产物处理。
     *
     * 无论输出槽是什么，都把产物塞进熔炉聚合槽：
     *   - 输出槽为空 → 创建熔炉聚合槽
     *   - 输出槽是熔炉聚合槽 → 直接加入
     *   - 输出槽是普通物品 → 把该物品和产物一起包成熔炉聚合槽
     *   - 输出槽是普通聚合槽 → 把它的所有子物品和产物一起包成熔炉聚合槽
     */
    @Unique
    private static void agstack_handleDifferentIdOutput(ServerWorld world,
                                                        AbstractFurnaceBlockEntity blockEntity,
                                                        ItemStack result) {
        ItemStack outputStack = blockEntity.getStack(AGSTACK_OUTPUT_SLOT);

        // 输出槽为空 → 创建熔炉聚合槽
        if (outputStack.isEmpty()) {
            List<ItemStack> products = new ArrayList<>();
            products.add(result.copy());
            blockEntity.setStack(AGSTACK_OUTPUT_SLOT,
                    AggregatedStackComponent.createFurnaceAggregatedStack(products));
            return;
        }

        AggregatedStackComponent outputComp = outputStack.get(ModDataComponents.AGGREGATED_STACK);

        // 输出槽是熔炉聚合槽 → 直接加入
        if (outputComp != null && outputComp.isFurnaceMode()) {
            AggregatedStackComponent newComp = outputComp.addSubItem(result);
            blockEntity.setStack(AGSTACK_OUTPUT_SLOT,
                    AggregatedStackComponent.createAggregatedStack(newComp));
            return;
        }

        // 输出槽是普通物品或普通聚合槽 → 一起包成熔炉聚合槽
        List<ItemStack> products = new ArrayList<>();
        if (outputComp != null) {
            // 普通聚合槽 → 把它的所有子物品都拿出来
            for (ItemStack sub : outputComp.subItems()) {
                products.add(sub.copy());
            }
        } else {
            // 普通物品 → 直接加入
            products.add(outputStack.copy());
        }
        products.add(result.copy());

        blockEntity.setStack(AGSTACK_OUTPUT_SLOT,
                AggregatedStackComponent.createFurnaceAggregatedStack(products));
    }

    // ==================== 掉落 ====================

    @Unique
    private static void agstack_dropAboveFurnace(ServerWorld world,
                                                 AbstractFurnaceBlockEntity blockEntity,
                                                 ItemStack stack) {
        if (stack.isEmpty()) return;
        BlockPos pos = blockEntity.getPos();
        double x = pos.getX() + 0.5;
        double y = pos.getY() + 1.0;
        double z = pos.getZ() + 0.5;
        net.minecraft.entity.ItemEntity itemEntity = new net.minecraft.entity.ItemEntity(
                world, x, y, z, stack.copy());
        world.spawnEntity(itemEntity);
    }
}