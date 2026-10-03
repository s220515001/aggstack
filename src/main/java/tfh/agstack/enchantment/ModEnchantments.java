package tfh.agstack.enchantment;

import net.minecraft.enchantment.Enchantment;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import tfh.agstack.Agstack;

public final class ModEnchantments {

    /**
     * 共鸣附魔的注册键。
     * 附魔本身由数据包 JSON 定义，代码中只持有键用于查询。
     */
    public static final RegistryKey<Enchantment> RESONANCE_KEY =
            RegistryKey.of(
                    RegistryKeys.ENCHANTMENT,
                    Agstack.id("resonance")
            );

    private ModEnchantments() {}

    /**
     * 空方法，保留调用点兼容性。
     * 附魔由数据包加载，无需代码注册。
     */
    public static void initialize() {
        // 数据包加载附魔，代码中无需操作
    }
}