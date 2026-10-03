package tfh.agstack.api;

import net.minecraft.item.ItemStack;
import tfh.agstack.component.AggregatedStackComponent;
import tfh.agstack.component.ModDataComponents;

import java.util.ArrayList;
import java.util.List;

/**
 * 对外 API：方便其他模组或代码片段创建、操作聚合槽。
 */
public class AggregatedStackHelper {

    /**
     * 将两个物品栈合并为一个普通聚合槽。
     * 外层 ItemStack 的 Item 类型与 a 一致，a 作为主物品。
     */
    public static ItemStack mergeIntoAggregated(ItemStack a, ItemStack b) {
        if (a.isEmpty() || b.isEmpty()) {
            return a.isEmpty() ? b.copy() : a.copy();
        }
        List<ItemStack> subItems = new ArrayList<>();
        subItems.add(a.copy());
        subItems.add(b.copy());
        AggregatedStackComponent newComp = new AggregatedStackComponent(
                subItems,
                0,
                false
        );
        return AggregatedStackComponent.createAggregatedStack(newComp);
    }

    /**
     * 从聚合槽中取出一份主物品（数量1）作为独立 ItemStack。
     * 若外层不是聚合槽则返回 EMPTY。
     */
    public static ItemStack extractOnePrimary(ItemStack aggregated) {
        if (aggregated.isEmpty()) return ItemStack.EMPTY;
        AggregatedStackComponent comp = aggregated.get(ModDataComponents.AGGREGATED_STACK);
        if (comp == null || comp.isEmpty()) return ItemStack.EMPTY;

        ItemStack primary = comp.getPrimary().copy();
        primary.setCount(1);
        primary.remove(ModDataComponents.AGGREGATED_STACK);
        return primary;
    }

    /**
     * 判断物品栈是否为聚合槽。
     */
    public static boolean isAggregated(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        AggregatedStackComponent comp = stack.get(ModDataComponents.AGGREGATED_STACK);
        return comp != null && !comp.isEmpty();
    }

    /**
     * 判断物品栈是否为熔炉聚合槽。
     */
    public static boolean isFurnaceAggregated(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        AggregatedStackComponent comp = stack.get(ModDataComponents.AGGREGATED_STACK);
        return comp != null && !comp.isEmpty() && comp.isFurnaceMode();
    }

    /**
     * 获取聚合槽中子物品的数量（外层不算）。
     */
    public static int getSubItemCount(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return 0;
        AggregatedStackComponent comp = stack.get(ModDataComponents.AGGREGATED_STACK);
        if (comp == null) return 0;
        return comp.getSubItemCount();
    }

    /**
     * 创建一个空外壳的普通聚合槽（通常不直接使用，主要用于构造）。
     */
    public static ItemStack createNormalAggregated(List<ItemStack> subItems, int primaryIndex) {
        if (subItems == null || subItems.isEmpty()) return ItemStack.EMPTY;
        int idx = Math.max(0, Math.min(primaryIndex, subItems.size() - 1));
        AggregatedStackComponent comp = new AggregatedStackComponent(
                new ArrayList<>(subItems),
                idx,
                false
        );
        return AggregatedStackComponent.createAggregatedStack(comp);
    }

    /**
     * 创建熔炉聚合槽。
     */
    public static ItemStack createFurnaceAggregated(List<ItemStack> products) {
        if (products == null || products.isEmpty()) return ItemStack.EMPTY;
        return AggregatedStackComponent.createFurnaceAggregatedStack(new ArrayList<>(products));
    }
}