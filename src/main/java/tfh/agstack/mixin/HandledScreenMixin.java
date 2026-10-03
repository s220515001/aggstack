package tfh.agstack.mixin;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.Slot;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import tfh.agstack.component.AggregatedStackComponent;
import tfh.agstack.component.ModDataComponents;
import tfh.agstack.config.ModConfig;
import tfh.agstack.network.TrashDeletePayload;
import tfh.agstack.network.TrashUndoPayload;
import tfh.agstack.resonance.ResonanceCalculator;
import tfh.agstack.screen.ExpandedPanel;

import java.util.List;

@Mixin(HandledScreen.class)
public abstract class HandledScreenMixin {

    @Shadow protected int x;
    @Shadow protected int y;

    @Shadow public abstract Slot getSlotAt(double x, double y);

    @Unique
    private HandledScreen<?> getScreen() {
        return (HandledScreen<?>) (Object) this;
    }

    @Unique private boolean deleteKeyDown = false;
    @Unique private boolean deleteDragging = false;
    @Unique private int lastDeletedSlotId = -1;

    // ==================== 渲染（聚合槽显示） ====================

    @Inject(method = "drawSlot", at = @At("HEAD"), cancellable = true)
    private void renderAggregatedSlot(DrawContext context, Slot slot, CallbackInfo ci) {
        ItemStack stack = slot.getStack();
        AggregatedStackComponent comp = stack.get(ModDataComponents.AGGREGATED_STACK);
        if (comp != null && !comp.subItems().isEmpty()) {
            ItemStack primary = comp.getPrimary();
            if (!primary.isEmpty()) {
                int slotX = slot.x;
                int slotY = slot.y;
                context.getMatrices().push();
                context.getMatrices().translate(slotX, slotY, 0);
                context.drawItem(primary, 0, 0);
                if (primary.isDamageable()) {
                    renderItemDamageBar(context, primary, 0, 0);
                }
                if (primary.hasGlint()) {
                    context.drawItem(primary, 0, 0);
                }
                String countStr = String.valueOf(comp.totalCount());
                var textRenderer = MinecraftClient.getInstance().textRenderer;
                int countX = 16 - textRenderer.getWidth(countStr);
                int countY = 16 - 10;
                context.getMatrices().push();
                context.getMatrices().translate(0, 0, 300);
                context.drawText(textRenderer, countStr, countX, countY, 0xFFFFFF, true);
                context.getMatrices().pop();

                // ========== 熔炉聚合槽特殊视觉标识 ==========
                if (comp.isFurnaceMode()) {
                    context.drawBorder(-1, -1, 18, 18, 0xFFFF8800);
                    context.getMatrices().push();
                    context.getMatrices().translate(0, 0, 400);
                    context.drawText(textRenderer, "炉", -1, -1, 0xFFFF8800, true);
                    context.getMatrices().pop();
                } else {
                    // ========== 共鸣附魔边框（仅非熔炉） ==========
                    renderResonanceBorders(context, comp, primary);
                }

                context.getMatrices().pop();
                ci.cancel();
            }
        }
    }

    /**
     * 渲染共鸣附魔边框：
     * - 主物品带共鸣且生效集合包含主物品 → 橙色（重合）
     * - 主物品带共鸣但不生效 → 黄色（主物品标识）
     * - 主物品无共鸣但聚合槽中生效 → 不渲染（展开面板内显示）
     * - 若共鸣未触发 → 主物品黄色
     */
    @Unique
    private void renderResonanceBorders(DrawContext context, AggregatedStackComponent comp, ItemStack primary) {
        ModConfig cfg = ModConfig.get();

        // 未启用共鸣 → 沿用黄色主物品边框
        if (!cfg.resonanceEnabled) {
            context.drawBorder(-1, -1, 18, 18, 0xFFFFFF00);
            return;
        }

        boolean trigger = ResonanceCalculator.shouldTriggerResonance(comp);
        if (!trigger) {
            // 未触发共鸣 → 普通聚合槽外观（仅黄色主物品边框）
            context.drawBorder(-1, -1, 18, 18, 0xFFFFFF00);
            return;
        }

        // 触发共鸣：计算生效集合
        List<ItemStack> effective = ResonanceCalculator.getEffectiveItems(comp);

        boolean primaryHasResonance = ResonanceCalculator.hasResonance(primary);
        boolean primaryInEffective = false;
        for (ItemStack s : effective) {
            // 同一对象引用（注意 AggregatedStackComponent 内的子物品实例引用）
            if (s == primary) { primaryInEffective = true; break; }
            // 或内容相等（相同 item + 相同 damage + 相同 NBT）
            if (ItemStack.areItemsAndComponentsEqual(s, primary)
                    && s.getDamage() == primary.getDamage()) {
                primaryInEffective = true; break;
            }
        }

        int borderColor;
        if (primaryHasResonance && primaryInEffective) {
            borderColor = 0xFFFF8800; // 橙色（两者重合）
        } else if (primaryHasResonance) {
            borderColor = 0xFFFFFF00; // 黄色（仅主物品）
        } else {
            // 主物品不带共鸣 → 不应该触发共鸣，但为安全起见给黄色
            borderColor = 0xFFFFFF00;
        }
        context.drawBorder(-1, -1, 18, 18, borderColor);
    }

    @Unique
    private void renderItemDamageBar(DrawContext context, ItemStack stack, int x, int y) {
        if (stack.isDamageable()) {
            int damage = stack.getDamage();
            int maxDamage = stack.getMaxDamage();
            if (damage > 0) {
                int barWidth = Math.round(13.0F - (float) damage * 13.0F / (float) maxDamage);
                context.fill(x + 2, y + 13, x + 2 + barWidth, y + 14, 0xFFFF0000);
            }
        }
    }

    // ==================== 渲染循环 ====================

    @Inject(method = "render", at = @At("TAIL"))
    private void onRender(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        ExpandedPanel.render(context, getScreen(), mouseX, mouseY);

        if (deleteKeyDown) {
            long handle = MinecraftClient.getInstance().getWindow().getHandle();
            if (GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_DELETE) == GLFW.GLFW_RELEASE) {
                deleteKeyDown = false;
                deleteDragging = false;
                lastDeletedSlotId = -1;
            }
        }

        if (deleteKeyDown && ModConfig.get().trashEnabled) {
            long handle = MinecraftClient.getInstance().getWindow().getHandle();
            boolean leftDown = GLFW.glfwGetMouseButton(handle, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
            if (leftDown) {
                handleTrashDrag(mouseX, mouseY);
            } else {
                deleteDragging = false;
                lastDeletedSlotId = -1;
            }
        } else {
            deleteDragging = false;
            lastDeletedSlotId = -1;
        }
    }

    @Unique
    private void handleTrashDrag(int mouseX, int mouseY) {
        HandledScreen<?> screen = getScreen();
        ModConfig config = ModConfig.get();
        if (!config.trashEnabled) return;
        if (!screen.getScreenHandler().getCursorStack().isEmpty()) return;

        Slot slot = getSlotAt(mouseX, mouseY);
        if (slot == null) return;
        if (slot.id == lastDeletedSlotId) return;
        if (slot.getStack().isEmpty()) return;

        ClientPlayNetworking.send(new TrashDeletePayload(screen.getScreenHandler().syncId, slot.id));
        lastDeletedSlotId = slot.id;
        deleteDragging = true;
    }

    // ==================== 鼠标点击 ====================

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void onMouseClicked(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        if (ExpandedPanel.onMouseClick(getScreen(), mouseX, mouseY, button)) {
            cir.setReturnValue(true);
            cir.cancel();
            return;
        }

        ModConfig config = ModConfig.get();
        HandledScreen<?> screen = getScreen();
        MinecraftClient client = MinecraftClient.getInstance();

        boolean deleteDown = GLFW.glfwGetKey(client.getWindow().getHandle(), GLFW.GLFW_KEY_DELETE) == GLFW.GLFW_PRESS;
        if (config.trashEnabled && deleteDown && button == 0) {
            if (!screen.getScreenHandler().getCursorStack().isEmpty()) {
                return;
            }
            Slot clickedSlot = getSlotAt(mouseX, mouseY);
            if (clickedSlot != null && !clickedSlot.getStack().isEmpty()) {
                ClientPlayNetworking.send(new TrashDeletePayload(screen.getScreenHandler().syncId, clickedSlot.id));
                cir.setReturnValue(true);
                cir.cancel();
                return;
            }
        }

        if (client.player == null) return;
        ItemStack cursor = client.player.currentScreenHandler.getCursorStack();
        if (cursor.isEmpty()) return;
        if (cursor.get(ModDataComponents.AGGREGATED_STACK) != null) {
            Slot slot = getSlotAt(mouseX, mouseY);
            if (slot == null) {
                cir.setReturnValue(true);
                cir.cancel();
            }
        }
    }

    // ==================== 键盘事件 ====================

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void onKeyPressed(int keyCode, int scanCode, int modifiers, CallbackInfoReturnable<Boolean> cir) {
        if (ExpandedPanel.onKeyPressed(getScreen(), keyCode, scanCode, modifiers)) {
            cir.setReturnValue(true);
            cir.cancel();
            return;
        }

        ModConfig config = ModConfig.get();
        HandledScreen<?> screen = getScreen();

        if (keyCode == GLFW.GLFW_KEY_DELETE) {
            deleteKeyDown = true;
            return;
        }

        if (config.trashEnabled) {
            boolean shiftDown = Screen.hasShiftDown();
            if (!shiftDown && keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                ClientPlayNetworking.send(new TrashUndoPayload(screen.getScreenHandler().syncId));
                cir.setReturnValue(true);
                cir.cancel();
            }
        }
    }
}