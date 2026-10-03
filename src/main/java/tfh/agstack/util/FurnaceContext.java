package tfh.agstack.util;

/**
 * 用于标记当前线程是否处于"熔炉消耗上下文"。
 * 在熔炉消耗主物品时调用 setFurnaceConsumption(true)，
 * ItemStackMixin 在 setCount(0) 时会检查此标记，若为 true 则执行
 * "移除主物品并提升下一个子物品"的逻辑，而非清空整个聚合槽。
 */
public final class FurnaceContext {

    private static final ThreadLocal<Boolean> FURNACE_CONSUMPTION =
            ThreadLocal.withInitial(() -> false);

    private FurnaceContext() {}

    public static void setFurnaceConsumption(boolean value) {
        FURNACE_CONSUMPTION.set(value);
    }

    public static boolean isFurnaceConsumption() {
        return FURNACE_CONSUMPTION.get();
    }

    public static void clear() {
        FURNACE_CONSUMPTION.remove();
    }
}