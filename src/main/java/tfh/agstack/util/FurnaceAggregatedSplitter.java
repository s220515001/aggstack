package tfh.agstack.util;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import tfh.agstack.component.AggregatedStackComponent;
import tfh.agstack.config.ModConfig;

import java.util.*;

/**
 * 熔炉聚合槽的拆分逻辑。
 * 当玩家从熔炉输出槽取出熔炉聚合槽时，调用此类的静态方法将聚合槽拆分为可放入背包的 ItemStack。
 */
public class FurnaceAggregatedSplitter {

    // 防止 while 死循环的硬上限
    private static final int MAX_ITERATIONS = 4096;

    /**
     * 将熔炉聚合槽拆分为多个可放入背包的 ItemStack。
     * 所有拆分后的物品优先放入玩家背包；背包空间不足时，扔到玩家脚下。
     */
    public static void splitAndGiveToPlayer(AggregatedStackComponent comp, PlayerEntity player,
                                            PlayerInventory inventory) {
        if (comp == null || comp.isEmpty()) return;

        List<ItemStack> products = comp.subItems();

        // 按物品ID分组（保留顺序）
        LinkedHashMap<String, List<ItemStack>> grouped = new LinkedHashMap<>();
        for (ItemStack sub : products) {
            if (sub == null || sub.isEmpty()) continue;  // 跳过空物品
            String key = Registries.ITEM.getId(sub.getItem()).toString();
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(sub.copy());
        }

        for (Map.Entry<String, List<ItemStack>> entry : grouped.entrySet()) {
            List<ItemStack> group = entry.getValue();
            if (group.isEmpty()) continue;

            int totalCount = group.size();
            ItemStack representative = group.get(0);

            // 空物品或 maxCount <= 0 的物品：逐个独立处理，防止死循环
            if (representative.isEmpty() || representative.getMaxCount() <= 0) {
                for (ItemStack sub : group) {
                    giveOrDrop(sub.copy(), player, inventory);
                }
                continue;
            }

            boolean stackable = representative.isStackable() && representative.getMaxCount() > 1;

            if (totalCount > 1 && !stackable) {
                // 数量 > 1 且物品本身不可堆叠
                ItemStack aggregated = tryCreateNormalAggregated(group);
                if (aggregated != null) {
                    giveOrDrop(aggregated, player, inventory);
                } else {
                    for (ItemStack sub : group) {
                        giveOrDrop(sub.copy(), player, inventory);
                    }
                }
            } else if (totalCount > 1) {
                // 数量 > 1 且物品本身可堆叠：直接堆叠为一个普通 ItemStack
                int maxStack = representative.getMaxCount();
                int remaining = totalCount;
                int iterations = 0;

                while (remaining > 0 && iterations++ < MAX_ITERATIONS) {
                    ItemStack chunk = representative.copy();
                    int size = Math.min(remaining, maxStack);
                    if (size <= 0) break;  // 防御：size 必须 > 0
                    chunk.setCount(size);
                    giveOrDrop(chunk, player, inventory);
                    remaining -= size;
                }
            } else {
                // 数量 = 1
                giveOrDrop(representative.copy(), player, inventory);
            }
        }
    }

    /**
     * 尝试将一组同种不可堆叠物品创建为普通聚合槽。
     * 返回 null 表示无法创建。
     */
    private static ItemStack tryCreateNormalAggregated(List<ItemStack> group) {
        if (group.isEmpty()) return null;
        ModConfig config = ModConfig.get();

        for (ItemStack sub : group) {
            if (sub.isEmpty()) return null;
            if (config.isBlacklisted(sub)) return null;
        }

        ItemStack representative = group.get(0);
        if (representative.getMaxCount() <= 0) return null;

        int maxSub = config.maxSubItems;
        if (group.size() > maxSub) {
            return null;
        }

        if (!config.allowStackableAggregation && representative.getMaxCount() > 1) {
            return null;
        }

        List<ItemStack> subItems = new ArrayList<>();
        for (ItemStack sub : group) {
            subItems.add(sub.copy());
        }
        AggregatedStackComponent normalComp = new AggregatedStackComponent(
                subItems, 0, false);
        return AggregatedStackComponent.createAggregatedStack(normalComp);
    }

    /**
     * 将物品放入玩家背包，如果背包满则扔到玩家脚下。
     */
    private static void giveOrDrop(ItemStack stack, PlayerEntity player, PlayerInventory inventory) {
        if (stack == null || stack.isEmpty()) return;

        // 先尝试放入背包
        if (inventory.insertStack(stack)) {
            return;
        }
        // 背包空间不足，扔到玩家脚下
        // 注意：insertStack 可能已部分插入，stack 的 count 已减少
        if (!stack.isEmpty()) {
            player.dropItem(stack, false);
        }
    }

    public static boolean isEmptyFurnaceAggregated(AggregatedStackComponent comp) {
        return comp == null || comp.isEmpty();
    }
}