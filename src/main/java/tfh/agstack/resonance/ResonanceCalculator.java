package tfh.agstack.resonance;

import com.mojang.datafixers.util.Either;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifierSlot;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.component.type.ToolComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.AxeItem;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Identifier;
import tfh.agstack.Agstack;
import tfh.agstack.component.AggregatedStackComponent;
import tfh.agstack.component.ModDataComponents;
import tfh.agstack.config.ModConfig;
import tfh.agstack.enchantment.ModEnchantments;

import java.util.*;

public final class ResonanceCalculator {

    public static final String ACCUMULATED_KEY = "agstack_resonance_accum";
    public static final String HAS_CONSUMED_KEY = "agstack_resonance_has_consumed";

    private static final int EFFICIENCY_HARD_CAP = 5;

    private ResonanceCalculator() {}

    // ==================== 触发判定 ====================

    public static boolean shouldTriggerResonance(AggregatedStackComponent comp) {
        if (comp == null || comp.isEmpty()) return false;
        ModConfig cfg = ModConfig.get();
        if (!cfg.resonanceEnabled) return false;
        if (comp.isFurnaceMode()) return false;
        return hasResonance(comp.getPrimary());
    }

    public static boolean hasResonance(ItemStack stack) {
        if (stack.isEmpty()) return false;
        ItemEnchantmentsComponent enchs = stack.get(DataComponentTypes.ENCHANTMENTS);
        if (enchs == null) return false;
        for (RegistryEntry<Enchantment> entry : enchs.getEnchantments()) {
            Either<RegistryKey<Enchantment>, Enchantment> keyOrValue = entry.getKeyOrValue();
            if (keyOrValue.left().isPresent()) {
                if (keyOrValue.left().get().equals(ModEnchantments.RESONANCE_KEY)) {
                    return enchs.getLevel(entry) > 0;
                }
            }
        }
        return false;
    }

    // ==================== 生效集合 ====================

    public static List<ItemStack> getEffectiveItems(AggregatedStackComponent comp) {
        ModConfig cfg = ModConfig.get();
        List<ItemStack> result = new ArrayList<>();
        float threshold = cfg.resonanceLowDurabilityThreshold / 100.0f;
        for (ItemStack sub : comp.subItems()) {
            if (!hasResonance(sub)) continue;
            if (!passesDurabilityThreshold(sub, threshold)) continue;
            result.add(sub);
        }
        return result;
    }

    public static boolean passesDurabilityThreshold(ItemStack stack, float threshold) {
        if (!stack.isDamageable()) return true;
        int max = stack.getMaxDamage();
        if (max <= 0) return true;
        int remaining = max - stack.getDamage();
        return (float) remaining / (float) max >= threshold;
    }

    public static boolean matchesCategory(ItemStack stack, ResonanceCategory category) {
        if (stack.isEmpty()) return false;
        ResonanceCategory c = ResonanceCategory.of(stack);
        if (c == category) return true;
        if (stack.getItem() instanceof AxeItem) {
            if (category == ResonanceCategory.WEAPON || category == ResonanceCategory.TOOL) {
                return true;
            }
        }
        return false;
    }

    // ==================== 附魔叠加 ====================

    public static Map<RegistryKey<Enchantment>, Integer> computeEnchantments(
            List<ItemStack> effective, boolean primaryIsTool) {
        ModConfig cfg = ModConfig.get();
        Map<RegistryKey<Enchantment>, Integer> result = new HashMap<>();
        boolean stackMode = cfg.resonanceEnchantmentStrategy == ModConfig.ResonanceStrategy.STACK;
        int limit = cfg.resonanceEnchantmentStackLimit;

        for (ItemStack stack : effective) {
            ItemEnchantmentsComponent enchs = stack.get(DataComponentTypes.ENCHANTMENTS);
            if (enchs == null) continue;
            for (RegistryEntry<Enchantment> entry : enchs.getEnchantments()) {
                RegistryKey<Enchantment> key = entry.getKeyOrValue().left().orElse(null);
                if (key == null) continue;
                if (key.equals(ModEnchantments.RESONANCE_KEY)) continue;
                if (key.equals(Enchantments.UNBREAKING)) continue;
                if (key.equals(Enchantments.EFFICIENCY) && !primaryIsTool) continue;

                int level = enchs.getLevel(entry);
                if (level <= 0) continue;

                if (stackMode) {
                    int merged = result.getOrDefault(key, 0) + level;
                    int effectiveLimit = limit;
                    if (key.equals(Enchantments.EFFICIENCY)) {
                        if (effectiveLimit <= 0 || effectiveLimit > EFFICIENCY_HARD_CAP) {
                            effectiveLimit = EFFICIENCY_HARD_CAP;
                        }
                    }
                    if (effectiveLimit > 0) merged = Math.min(merged, effectiveLimit);
                    result.put(key, merged);
                } else {
                    result.merge(key, level, Math::max);
                }
            }
        }
        return result;
    }

    public static ItemEnchantmentsComponent buildMergedEnchantments(
            List<ItemStack> effective, AggregatedStackComponent comp) {
        if (effective == null || effective.isEmpty()) return null;

        boolean primaryIsTool = comp.getPrimary().get(DataComponentTypes.TOOL) != null;
        Map<RegistryKey<Enchantment>, Integer> merged = computeEnchantments(effective, primaryIsTool);
        if (merged.isEmpty()) return null;

        Map<RegistryKey<Enchantment>, RegistryEntry<Enchantment>> entryMap = new HashMap<>();
        for (ItemStack stack : effective) {
            ItemEnchantmentsComponent enchs = stack.get(DataComponentTypes.ENCHANTMENTS);
            if (enchs == null) continue;
            for (RegistryEntry<Enchantment> entry : enchs.getEnchantments()) {
                RegistryKey<Enchantment> key = entry.getKeyOrValue().left().orElse(null);
                if (key != null) entryMap.putIfAbsent(key, entry);
            }
        }

        ItemEnchantmentsComponent.Builder builder =
                new ItemEnchantmentsComponent.Builder(ItemEnchantmentsComponent.DEFAULT);
        for (Map.Entry<RegistryKey<Enchantment>, Integer> e : merged.entrySet()) {
            RegistryEntry<Enchantment> entry = entryMap.get(e.getKey());
            if (entry != null && e.getValue() > 0) {
                builder.add(entry, e.getValue());
            }
        }
        return builder.build();
    }

    // ==================== 有效耐久等级 U ====================

    public static int computeEffectiveDurability(List<ItemStack> effective) {
        ModConfig cfg = ModConfig.get();
        int sum = 0;
        for (ItemStack stack : effective) {
            ItemEnchantmentsComponent enchs = stack.get(DataComponentTypes.ENCHANTMENTS);
            if (enchs == null) continue;
            for (RegistryEntry<Enchantment> entry : enchs.getEnchantments()) {
                RegistryKey<Enchantment> key = entry.getKeyOrValue().left().orElse(null);
                if (key == null) continue;
                if (key.equals(Enchantments.UNBREAKING)) {
                    sum += enchs.getLevel(entry);
                }
            }
        }
        int limit = cfg.resonanceDurabilityLimit;
        return limit > 0 ? Math.min(sum, limit) : sum;
    }

    private static int computeEffectiveDurabilityByIndices(AggregatedStackComponent comp,
                                                           Set<Integer> indices) {
        int sum = 0;
        for (int i : indices) {
            ItemEnchantmentsComponent enchs = comp.subItems().get(i)
                    .get(DataComponentTypes.ENCHANTMENTS);
            if (enchs == null) continue;
            for (RegistryEntry<Enchantment> entry : enchs.getEnchantments()) {
                RegistryKey<Enchantment> key = entry.getKeyOrValue().left().orElse(null);
                if (key == null) continue;
                if (key.equals(Enchantments.UNBREAKING)) {
                    sum += enchs.getLevel(entry);
                }
            }
        }
        return sum;
    }

    // ==================== 数值叠加 ====================

    public enum ResonanceNumericType {
        ATTACK_DAMAGE, ATTACK_SPEED, ARMOR, ARMOR_TOUGHNESS, KNOCKBACK_RESISTANCE
    }

    private static RegistryEntry<EntityAttribute> attributeOf(ResonanceNumericType type) {
        return switch (type) {
            case ATTACK_DAMAGE -> EntityAttributes.GENERIC_ATTACK_DAMAGE;
            case ATTACK_SPEED -> EntityAttributes.GENERIC_ATTACK_SPEED;
            case ARMOR -> EntityAttributes.GENERIC_ARMOR;
            case ARMOR_TOUGHNESS -> EntityAttributes.GENERIC_ARMOR_TOUGHNESS;
            case KNOCKBACK_RESISTANCE -> EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE;
        };
    }

    public static float computeNumeric(List<ItemStack> effective, ResonanceNumericType type) {
        ModConfig cfg = ModConfig.get();
        boolean stackMode = cfg.resonanceValueStrategy == ModConfig.ResonanceStrategy.STACK;
        RegistryEntry<EntityAttribute> target = attributeOf(type);
        float best = 0;
        float sum = 0;
        boolean any = false;

        for (ItemStack stack : effective) {
            float v = getAttributeValue(stack, target);
            if (v != 0) {
                any = true;
            }
            if (stackMode) sum += v;
            else if (v > best) best = v;
        }
        if (!any) return 0;
        return stackMode ? sum : best;
    }

    /**
     * 从 ItemStack 中读取属性值。
     * 1) 先读 ATTRIBUTE_MODIFIERS 组件（武器、额外修饰符）。
     * 2) 若为空且物品是护甲，则读取 ArmorItem 的基础护甲 / 韧性 / 击退抗性。
     */
    private static float getAttributeValue(ItemStack stack, RegistryEntry<EntityAttribute> attribute) {
        float v = 0;

        AttributeModifiersComponent attr = stack.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (attr != null) {
            for (AttributeModifiersComponent.Entry entry : attr.modifiers()) {
                if (entry.attribute().equals(attribute)) {
                    v += (float) entry.modifier().value();
                }
            }
        }

        if (v == 0 && stack.getItem() instanceof ArmorItem armorItem) {
            if (attribute.equals(EntityAttributes.GENERIC_ARMOR)) {
                v = armorItem.getProtection();
            } else if (attribute.equals(EntityAttributes.GENERIC_ARMOR_TOUGHNESS)) {
                v = armorItem.getToughness();
            } else if (attribute.equals(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE)) {
                v = armorItem.getMaterial().value().knockbackResistance();
            }
        }

        return v;
    }

    // ==================== 工具合并 ====================

    public static ToolComponent mergeToolComponents(ToolComponent original, List<ItemStack> effective) {
        ModConfig cfg = ModConfig.get();
        boolean stackMode = cfg.resonanceValueStrategy == ModConfig.ResonanceStrategy.STACK;

        List<ToolComponent.Rule> sources = new ArrayList<>();
        if (original != null) {
            sources.addAll(original.rules());
        }
        for (ItemStack sub : effective) {
            ToolComponent subTool = sub.get(DataComponentTypes.TOOL);
            if (subTool == null) continue;
            sources.addAll(subTool.rules());
        }

        if (sources.isEmpty()) return original;

        float finalSpeed;
        if (stackMode) {
            float sum = 0;
            boolean anyTool = false;
            for (ItemStack sub : effective) {
                if (ResonanceCategory.of(sub) != ResonanceCategory.TOOL) continue;
                ToolComponent subTool = sub.get(DataComponentTypes.TOOL);
                if (subTool == null) continue;
                sum += subTool.defaultMiningSpeed();
                anyTool = true;
            }
            finalSpeed = anyTool
                    ? sum
                    : (original != null ? original.defaultMiningSpeed() : 0);
        } else {
            float best = original != null ? original.defaultMiningSpeed() : 0;
            for (ItemStack sub : effective) {
                ToolComponent subTool = sub.get(DataComponentTypes.TOOL);
                if (subTool == null) continue;
                if (subTool.defaultMiningSpeed() > best) {
                    best = subTool.defaultMiningSpeed();
                }
            }
            finalSpeed = best;
        }

        if (finalSpeed > 32.0f) finalSpeed = 32.0f;

        int finalDamage = original != null ? original.damagePerBlock() : 1;
        for (ItemStack sub : effective) {
            ToolComponent subTool = sub.get(DataComponentTypes.TOOL);
            if (subTool == null) continue;
            if (subTool.damagePerBlock() > finalDamage) {
                finalDamage = subTool.damagePerBlock();
            }
        }

        Map<String, ToolComponent.Rule> ruleMap = new LinkedHashMap<>();
        for (ToolComponent.Rule rule : sources) {
            String key = rule.blocks().toString();
            ToolComponent.Rule existing = ruleMap.get(key);
            if (existing == null) {
                ruleMap.put(key, rule);
            } else {
                float speedA = existing.speed().orElse(1.0f);
                float speedB = rule.speed().orElse(1.0f);
                float mergedSpeed = Math.max(speedA, speedB);

                boolean correctA = existing.correctForDrops().orElse(false);
                boolean correctB = rule.correctForDrops().orElse(false);
                boolean mergedCorrect = correctA || correctB;

                ruleMap.put(key, new ToolComponent.Rule(
                        rule.blocks(),
                        Optional.of(mergedSpeed),
                        Optional.of(mergedCorrect)
                ));
            }
        }

        List<ToolComponent.Rule> mergedRules = new ArrayList<>(ruleMap.values());
        return new ToolComponent(mergedRules, finalSpeed, finalDamage);
    }

    // ==================== 属性组件构建 ====================

    private static Identifier uniqueModifierId(String base, AttributeModifierSlot slot,
                                               AggregatedStackComponent comp) {
        String itemName = comp.getPrimary().getItem().getRegistryEntry().getIdAsString()
                .replace(':', '_').replace('/', '_');
        int stableId = System.identityHashCode(comp);
        return Agstack.id(base + "_" + itemName + "_" + slot.asString() + "_" + stableId);
    }

    public static AttributeModifiersComponent buildResonanceAttributeModifiers(
            List<ItemStack> effective,
            AggregatedStackComponent comp,
            AttributeModifiersComponent originalAttrs) {

        if (effective == null || effective.isEmpty()) {
            return null;
        }

        AttributeModifiersComponent.Builder builder = AttributeModifiersComponent.builder();

        Set<RegistryEntry<EntityAttribute>> handled = new HashSet<>();
        handled.add(EntityAttributes.GENERIC_ATTACK_DAMAGE);
        handled.add(EntityAttributes.GENERIC_ATTACK_SPEED);
        handled.add(EntityAttributes.GENERIC_ARMOR);
        handled.add(EntityAttributes.GENERIC_ARMOR_TOUGHNESS);
        handled.add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE);

        if (originalAttrs != null) {
            for (AttributeModifiersComponent.Entry e : originalAttrs.modifiers()) {
                if (!handled.contains(e.attribute())) {
                    builder.add(e.attribute(), e.modifier(), e.slot());
                }
            }
        }

        boolean any = false;

        // ---- 攻击伤害（叠加）----
        float mergedDamage = computeNumeric(effective, ResonanceNumericType.ATTACK_DAMAGE);
        float origDamage = extractAttribute(originalAttrs, EntityAttributes.GENERIC_ATTACK_DAMAGE);
        float finalDamage = mergedDamage != 0 ? mergedDamage : origDamage;
        if (finalDamage != 0) {
            Identifier id = uniqueModifierId("resonance_attack_damage", AttributeModifierSlot.MAINHAND, comp);
            builder.add(EntityAttributes.GENERIC_ATTACK_DAMAGE,
                    new EntityAttributeModifier(id, finalDamage, EntityAttributeModifier.Operation.ADD_VALUE),
                    AttributeModifierSlot.MAINHAND);
            any = true;
        }

        // ---- 攻击速度（不叠加，始终使用主物品原始值）----
        float origSpeed = extractAttribute(originalAttrs, EntityAttributes.GENERIC_ATTACK_SPEED);
        float finalSpeed = origSpeed;
        if (finalSpeed != 0) {
            Identifier id = uniqueModifierId("resonance_attack_speed", AttributeModifierSlot.MAINHAND, comp);
            builder.add(EntityAttributes.GENERIC_ATTACK_SPEED,
                    new EntityAttributeModifier(id, finalSpeed, EntityAttributeModifier.Operation.ADD_VALUE),
                    AttributeModifierSlot.MAINHAND);
            any = true;
        }

        // ---- 护甲（叠加）----
        float mergedArmor = computeNumeric(effective, ResonanceNumericType.ARMOR);
        float origArmor = extractAttribute(originalAttrs, EntityAttributes.GENERIC_ARMOR);
        float finalArmor = mergedArmor != 0 ? mergedArmor : origArmor;
        if (finalArmor != 0) {
            Identifier id = uniqueModifierId("resonance_armor", AttributeModifierSlot.ARMOR, comp);
            builder.add(EntityAttributes.GENERIC_ARMOR,
                    new EntityAttributeModifier(id, finalArmor, EntityAttributeModifier.Operation.ADD_VALUE),
                    AttributeModifierSlot.ARMOR);
            any = true;
        }

        // ---- 护甲韧性（叠加）----
        float mergedToughness = computeNumeric(effective, ResonanceNumericType.ARMOR_TOUGHNESS);
        float origToughness = extractAttribute(originalAttrs, EntityAttributes.GENERIC_ARMOR_TOUGHNESS);
        float finalToughness = mergedToughness != 0 ? mergedToughness : origToughness;
        if (finalToughness != 0) {
            Identifier id = uniqueModifierId("resonance_armor_toughness", AttributeModifierSlot.ARMOR, comp);
            builder.add(EntityAttributes.GENERIC_ARMOR_TOUGHNESS,
                    new EntityAttributeModifier(id, finalToughness, EntityAttributeModifier.Operation.ADD_VALUE),
                    AttributeModifierSlot.ARMOR);
            any = true;
        }

        // ---- 击退抗性（叠加）----
        float mergedKnockback = computeNumeric(effective, ResonanceNumericType.KNOCKBACK_RESISTANCE);
        float origKnockback = extractAttribute(originalAttrs, EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE);
        float finalKnockback = mergedKnockback != 0 ? mergedKnockback : origKnockback;
        if (finalKnockback != 0) {
            Identifier id = uniqueModifierId("resonance_knockback_resistance", AttributeModifierSlot.ARMOR, comp);
            builder.add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE,
                    new EntityAttributeModifier(id, finalKnockback, EntityAttributeModifier.Operation.ADD_VALUE),
                    AttributeModifierSlot.ARMOR);
            any = true;
        }

        if (!any) {
            boolean hasOther = originalAttrs != null && !originalAttrs.modifiers().isEmpty();
            if (!hasOther) {
                return null;
            }
        }
        return builder.build();
    }

    public static AttributeModifiersComponent computeMergedAttributeModifiers(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;

        AggregatedStackComponent comp = stack.get(ModDataComponents.AGGREGATED_STACK);
        if (comp == null || comp.isEmpty()) return null;
        if (!shouldTriggerResonance(comp)) return null;

        List<ItemStack> effective = getEffectiveItems(comp);
        if (effective.isEmpty()) return null;

        AttributeModifiersComponent originalAttrs = stack.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        return buildResonanceAttributeModifiers(effective, comp, originalAttrs);
    }

    private static float extractAttribute(AttributeModifiersComponent attrs, RegistryEntry<EntityAttribute> attr) {
        if (attrs == null) return 0;
        float v = 0;
        for (AttributeModifiersComponent.Entry e : attrs.modifiers()) {
            if (e.attribute().equals(attr)) {
                v += (float) e.modifier().value();
            }
        }
        return v;
    }

    // ==================== 同时耗尽 ====================

    public static void applySimultaneousDurabilityLoss(AggregatedStackComponent comp,
                                                       ResonanceCategory category,
                                                       LivingEntity holder) {
        ModConfig cfg = ModConfig.get();
        float threshold = cfg.resonanceLowDurabilityThreshold / 100.0f;

        Set<Integer> effectiveIndices = new HashSet<>();
        for (int i = 0; i < comp.subItems().size(); i++) {
            ItemStack s = comp.subItems().get(i);
            if (!hasResonance(s)) continue;
            if (!passesDurabilityThreshold(s, threshold)) continue;
            effectiveIndices.add(i);
        }
        if (effectiveIndices.isEmpty()) return;

        int U = computeEffectiveDurabilityByIndices(comp, effectiveIndices);
        if (cfg.resonanceDurabilityLimit > 0) U = Math.min(U, cfg.resonanceDurabilityLimit);

        List<Integer> categoryIndices = new ArrayList<>();
        int maxD = 0;
        for (int i : effectiveIndices) {
            ItemStack s = comp.subItems().get(i);
            if (!matchesCategory(s, category)) continue;
            if (!s.isDamageable()) continue;
            int rem = s.getMaxDamage() - s.getDamage();
            if (rem <= 0) continue;
            categoryIndices.add(i);
            if (rem > maxD) maxD = rem;
        }
        if (maxD <= 0) return;

        Random random = new Random();
        for (int i : categoryIndices) {
            ItemStack stack = comp.subItems().get(i);
            int d_i = stack.getMaxDamage() - stack.getDamage();
            if (d_i <= 0) continue;
            if (random.nextDouble() >= 1.0 / (U + 1)) continue;
            double deduct = (double) d_i * (U + 1) / (double) maxD;
            applyFractionalDamage(stack, deduct, holder);
        }
    }

    private static void applyFractionalDamage(ItemStack stack, double amount, LivingEntity holder) {
        NbtCompound nbt = getOrCreateCustomNbt(stack);
        double accum = nbt.contains(ACCUMULATED_KEY) ? nbt.getFloat(ACCUMULATED_KEY) : 0.0;
        accum += amount;
        boolean hasConsumed = nbt.getBoolean(HAS_CONSUMED_KEY);

        while (accum >= 1.0) {
            accum -= 1.0;
            int max = stack.getMaxDamage();
            int newDamage = stack.getDamage() + 1;
            if (newDamage > max) newDamage = max;
            stack.setDamage(newDamage);
            hasConsumed = true;
            if (newDamage >= max) break;
        }

        nbt.putFloat(ACCUMULATED_KEY, (float) accum);
        nbt.putBoolean(HAS_CONSUMED_KEY, hasConsumed);
        writeCustomNbt(stack, nbt);
    }

    public static NbtCompound getOrCreateCustomNbt(ItemStack stack) {
        NbtComponent comp = stack.get(DataComponentTypes.CUSTOM_DATA);
        return comp != null ? comp.copyNbt() : new NbtCompound();
    }

    public static void writeCustomNbt(ItemStack stack, NbtCompound nbt) {
        stack.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(nbt));
    }

    // ==================== 规则 X ====================

    public static void applyRuleX(ItemStack stack) {
        if (stack.isEmpty() || !stack.isDamageable()) return;
        NbtCompound nbt = getOrCreateCustomNbt(stack);
        if (!nbt.contains(ACCUMULATED_KEY)) return;

        float accum = nbt.getFloat(ACCUMULATED_KEY);
        boolean hasConsumed = nbt.getBoolean(HAS_CONSUMED_KEY);

        int extraDamage = 0;
        if (!hasConsumed) {
            extraDamage = 1;
        } else {
            if (accum >= 0.5f) extraDamage = 1;
        }

        if (extraDamage > 0) {
            int newDamage = Math.min(stack.getDamage() + extraDamage, stack.getMaxDamage() - 1);
            stack.setDamage(newDamage);
        }

        nbt.remove(ACCUMULATED_KEY);
        nbt.remove(HAS_CONSUMED_KEY);
        writeCustomNbt(stack, nbt);
    }

    public static void clearResonanceData(ItemStack stack) {
        NbtCompound nbt = getOrCreateCustomNbt(stack);
        if (nbt.contains(ACCUMULATED_KEY) || nbt.contains(HAS_CONSUMED_KEY)) {
            nbt.remove(ACCUMULATED_KEY);
            nbt.remove(HAS_CONSUMED_KEY);
            writeCustomNbt(stack, nbt);
        }
    }
}