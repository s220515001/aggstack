package tfh.agstack.config;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.CyclingButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import tfh.agstack.network.ConfigSyncPayload;

public class ResonanceConfigScreen extends Screen {
    private final Screen parent;
    private ModConfig workingConfig;

    private CyclingButtonWidget<Boolean> enabledToggle;
    private CyclingButtonWidget<ModConfig.ResonanceStrategy> valueStrategyButton;
    private CyclingButtonWidget<ModConfig.ResonanceStrategy> enchantStrategyButton;
    private TextFieldWidget enchantStackLimitField;
    private TextFieldWidget durabilityLimitField;
    private TextFieldWidget lowDurabilityThresholdField;

    private ButtonWidget doneButton;
    private ButtonWidget cancelButton;

    private static final int ITEM_SPACING = 32;
    private static final int CONTENT_START_Y = 50;

    public ResonanceConfigScreen(Screen parent) {
        super(Text.translatable("agstack.config.resonance.title"));
        this.parent = parent;
        ModConfig current = ModConfig.get();
        this.workingConfig = new ModConfig();
        // 复制所有字段
        workingConfig.enabled = current.enabled;
        workingConfig.maxSubItems = current.maxSubItems;
        workingConfig.autoPickupStack = current.autoPickupStack;
        workingConfig.expandKey = current.expandKey;
        workingConfig.expandBehavior = current.expandBehavior;
        workingConfig.deathDrop = current.deathDrop;
        workingConfig.creativeAutoStack = current.creativeAutoStack;
        workingConfig.splitKey = current.splitKey;
        workingConfig.configKey = current.configKey;
        workingConfig.allowWeaponDifferentMaterial = current.allowWeaponDifferentMaterial;
        workingConfig.allowArmorDifferentMaterial = current.allowArmorDifferentMaterial;
        workingConfig.allowStackableAggregation = current.allowStackableAggregation;
        workingConfig.disableScrollWhileSprinting = current.disableScrollWhileSprinting;
        workingConfig.trashEnabled = current.trashEnabled;
        workingConfig.trashRetentionSeconds = current.trashRetentionSeconds;
        workingConfig.blacklistedItems = new java.util.HashSet<>(current.blacklistedItems);
        // 共鸣
        workingConfig.resonanceEnabled = current.resonanceEnabled;
        workingConfig.resonanceValueStrategy = current.resonanceValueStrategy;
        workingConfig.resonanceEnchantmentStrategy = current.resonanceEnchantmentStrategy;
        workingConfig.resonanceEnchantmentStackLimit = current.resonanceEnchantmentStackLimit;
        workingConfig.resonanceDurabilityLimit = current.resonanceDurabilityLimit;
        workingConfig.resonanceLowDurabilityThreshold = current.resonanceLowDurabilityThreshold;
    }

    @Override
    protected void init() {
        super.init();
        int centerX = width / 2;

        enabledToggle = CyclingButtonWidget.onOffBuilder(workingConfig.resonanceEnabled)
                .build(0, 0, 200, 20, Text.translatable("agstack.config.resonance.enabled"));

        valueStrategyButton = CyclingButtonWidget.<ModConfig.ResonanceStrategy>builder(s ->
                        Text.translatable("agstack.config.resonance.strategy." + s.name().toLowerCase()))
                .values(ModConfig.ResonanceStrategy.values())
                .initially(workingConfig.resonanceValueStrategy)
                .build(0, 0, 200, 20, Text.translatable("agstack.config.resonance.value_strategy"));

        enchantStrategyButton = CyclingButtonWidget.<ModConfig.ResonanceStrategy>builder(s ->
                        Text.translatable("agstack.config.resonance.strategy." + s.name().toLowerCase()))
                .values(ModConfig.ResonanceStrategy.values())
                .initially(workingConfig.resonanceEnchantmentStrategy)
                .build(0, 0, 200, 20, Text.translatable("agstack.config.resonance.enchant_strategy"));

        enchantStackLimitField = new TextFieldWidget(textRenderer, 0, 0, 100, 20, Text.empty());
        enchantStackLimitField.setText(String.valueOf(workingConfig.resonanceEnchantmentStackLimit));
        enchantStackLimitField.setTextPredicate(s -> s.isEmpty() || s.matches("\\d+"));

        durabilityLimitField = new TextFieldWidget(textRenderer, 0, 0, 100, 20, Text.empty());
        durabilityLimitField.setText(String.valueOf(workingConfig.resonanceDurabilityLimit));
        durabilityLimitField.setTextPredicate(s -> s.isEmpty() || s.matches("\\d+"));

        lowDurabilityThresholdField = new TextFieldWidget(textRenderer, 0, 0, 100, 20, Text.empty());
        lowDurabilityThresholdField.setText(String.valueOf(workingConfig.resonanceLowDurabilityThreshold));
        lowDurabilityThresholdField.setTextPredicate(s -> {
            if (s.isEmpty()) return true;
            if (!s.matches("\\d+")) return false;
            try { int v = Integer.parseInt(s); return v >= 1 && v <= 100; } catch (Exception e) { return false; }
        });

        doneButton = ButtonWidget.builder(Text.translatable("gui.done"), b -> saveAndClose())
                .dimensions(width - 110, height - 45, 100, 20).build();
        cancelButton = ButtonWidget.builder(Text.translatable("gui.cancel"), b -> close())
                .dimensions(width - 110, height - 22, 100, 20).build();

        // 添加drawableChild以便自动处理焦点
        addDrawableChild(enabledToggle);
        addDrawableChild(valueStrategyButton);
        addDrawableChild(enchantStrategyButton);
        addDrawableChild(enchantStackLimitField);
        addDrawableChild(durabilityLimitField);
        addDrawableChild(lowDurabilityThresholdField);
        addDrawableChild(doneButton);
        addDrawableChild(cancelButton);

        updateWidgetStates();
    }

    private void updateWidgetStates() {
        boolean enabled = workingConfig.resonanceEnabled;
        valueStrategyButton.active = enabled;
        enchantStrategyButton.active = enabled;
        enchantStackLimitField.setEditable(enabled);
        durabilityLimitField.setEditable(enabled);
        lowDurabilityThresholdField.setEditable(enabled);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 20, 0xFFFFFF);

        int centerX = width / 2;
        int currentY = CONTENT_START_Y;

        enabledToggle.setX(centerX - 100);
        enabledToggle.setY(currentY);
        enabledToggle.render(context, mouseX, mouseY, delta);
        currentY += ITEM_SPACING;

        context.drawText(textRenderer, Text.translatable("agstack.config.resonance.value_strategy"), centerX - 100, currentY + 5, 0xFFFFFF, true);
        valueStrategyButton.setX(centerX + 10);
        valueStrategyButton.setY(currentY);
        valueStrategyButton.render(context, mouseX, mouseY, delta);
        currentY += ITEM_SPACING;

        context.drawText(textRenderer, Text.translatable("agstack.config.resonance.enchant_strategy"), centerX - 100, currentY + 5, 0xFFFFFF, true);
        enchantStrategyButton.setX(centerX + 10);
        enchantStrategyButton.setY(currentY);
        enchantStrategyButton.render(context, mouseX, mouseY, delta);
        currentY += ITEM_SPACING;

        context.drawText(textRenderer, Text.translatable("agstack.config.resonance.enchant_stack_limit"), centerX - 100, currentY + 5, 0xFFFFFF, true);
        enchantStackLimitField.setX(centerX + 10);
        enchantStackLimitField.setY(currentY);
        enchantStackLimitField.render(context, mouseX, mouseY, delta);
        context.drawText(textRenderer, Text.translatable("agstack.config.resonance.enchant_stack_limit.hint"), centerX + 120, currentY + 5, 0x888888, false);
        currentY += ITEM_SPACING;

        context.drawText(textRenderer, Text.translatable("agstack.config.resonance.durability_limit"), centerX - 100, currentY + 5, 0xFFFFFF, true);
        durabilityLimitField.setX(centerX + 10);
        durabilityLimitField.setY(currentY);
        durabilityLimitField.render(context, mouseX, mouseY, delta);
        currentY += ITEM_SPACING;

        context.drawText(textRenderer, Text.translatable("agstack.config.resonance.low_durability_threshold"), centerX - 100, currentY + 5, 0xFFFFFF, true);
        lowDurabilityThresholdField.setX(centerX + 10);
        lowDurabilityThresholdField.setY(currentY);
        lowDurabilityThresholdField.render(context, mouseX, mouseY, delta);
        context.drawText(textRenderer, "%", centerX + 115, currentY + 5, 0xFFFFFF, false);

        doneButton.render(context, mouseX, mouseY, delta);
        cancelButton.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (enabledToggle.isMouseOver(mouseX, mouseY)) {
            enabledToggle.mouseClicked(mouseX, mouseY, button);
            workingConfig.resonanceEnabled = enabledToggle.getValue();
            updateWidgetStates();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void saveAndClose() {
        workingConfig.resonanceValueStrategy = valueStrategyButton.getValue();
        workingConfig.resonanceEnchantmentStrategy = enchantStrategyButton.getValue();
        try {
            String s = enchantStackLimitField.getText().trim();
            workingConfig.resonanceEnchantmentStackLimit = s.isEmpty() ? 0 : Integer.parseInt(s);
        } catch (NumberFormatException ignored) { workingConfig.resonanceEnchantmentStackLimit = 0; }
        try {
            String s = durabilityLimitField.getText().trim();
            workingConfig.resonanceDurabilityLimit = s.isEmpty() ? 3 : Integer.parseInt(s);
        } catch (NumberFormatException ignored) { workingConfig.resonanceDurabilityLimit = 3; }
        try {
            String s = lowDurabilityThresholdField.getText().trim();
            int v = s.isEmpty() ? 5 : Integer.parseInt(s);
            workingConfig.resonanceLowDurabilityThreshold = Math.max(1, Math.min(100, v));
        } catch (NumberFormatException ignored) { workingConfig.resonanceLowDurabilityThreshold = 5; }

        ModConfig.updateFrom(workingConfig);
        if (client != null && client.getNetworkHandler() != null) {
            ClientPlayNetworking.send(new ConfigSyncPayload(workingConfig));
        }
        close();
    }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent);
    }
}