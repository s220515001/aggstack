package tfh.agstack.resonance;

import net.minecraft.item.*;

public enum ResonanceCategory {
    WEAPON,     // 剑、斧、三叉戟
    TOOL,       // 镐、斧、铲、锄
    ARMOR,      // 头盔、胸甲、护腿、靴子
    ELYTRA,     // 鞘翅
    SHIELD,     // 盾牌
    BOW;        // 弓、弩

    public static ResonanceCategory of(ItemStack stack) {
        if (stack.isEmpty()) return null;
        Item item = stack.getItem();
        if (item instanceof ElytraItem) return ELYTRA;
        if (item instanceof ShieldItem) return SHIELD;
        if (item instanceof BowItem || item instanceof CrossbowItem) return BOW;
        if (item instanceof ArmorItem) return ARMOR;
        if (item instanceof TridentItem) return WEAPON;
        if (item instanceof AxeItem) return WEAPON; // 斧类同时作为武器
        if (item instanceof SwordItem) return WEAPON;
        if (item instanceof PickaxeItem || item instanceof ShovelItem || item instanceof HoeItem) return TOOL;
        return null;
    }

    public boolean isToolLike() {
        return this == TOOL || this == WEAPON;
    }
}