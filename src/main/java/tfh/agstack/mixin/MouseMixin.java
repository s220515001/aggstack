package tfh.agstack.mixin;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.Slot;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfh.agstack.AgstackClient;
import tfh.agstack.component.AggregatedStackComponent;
import tfh.agstack.component.ModDataComponents;
import tfh.agstack.config.ModConfig;
import tfh.agstack.network.CycleArmorPrimaryPayload;
import tfh.agstack.network.CyclePrimaryPayload;
import tfh.agstack.network.CycleSlotPrimaryPayload;

@Mixin(Mouse.class)
public class MouseMixin {

    @Inject(method = "onMouseScroll", at = @At("HEAD"), cancellable = true)
    private void onMouseScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        MinecraftClient client = MinecraftClient.getInstance();
        ModConfig config = ModConfig.get();

        boolean ctrlDown = net.minecraft.client.util.InputUtil.isKeyPressed(
                client.getWindow().getHandle(),
                GLFW.GLFW_KEY_LEFT_CONTROL
        ) || net.minecraft.client.util.InputUtil.isKeyPressed(
                client.getWindow().getHandle(),
                GLFW.GLFW_KEY_RIGHT_CONTROL
        );

        // 新增：如果启用“疾跑禁用滚轮”，且疾跑键（左/右Ctrl）按下，则直接拦截所有滚轮事件（包括 Ctrl+滚轮）
        if (config.disableScrollWhileSprinting) {
            boolean sprintKeyDown = net.minecraft.client.util.InputUtil.isKeyPressed(
                    client.getWindow().getHandle(),
                    GLFW.GLFW_KEY_LEFT_CONTROL
            ) || net.minecraft.client.util.InputUtil.isKeyPressed(
                    client.getWindow().getHandle(),
                    GLFW.GLFW_KEY_RIGHT_CONTROL
            );
            if (sprintKeyDown) {
                ci.cancel();
                return;
            }
        }

        int armorSwitchKey = AgstackClient.getArmorSwitchKeyCode();
        boolean armorSwitchDown = net.minecraft.client.util.InputUtil.isKeyPressed(
                client.getWindow().getHandle(),
                armorSwitchKey
        );

        // === Ctrl + 滚轮：切换聚合物品（GUI 和无 GUI 均支持） ===
        if (ctrlDown) {
            // 有 GUI 时：检测悬停槽位
            if (client.currentScreen instanceof HandledScreen<?> handledScreen) {
                HandledScreenAccessor accessor = (HandledScreenAccessor) handledScreen;
                double scaleFactor = client.getWindow().getScaleFactor();
                double mouseX = client.mouse.getX() / scaleFactor;
                double mouseY = client.mouse.getY() / scaleFactor;

                Slot hoveredSlot = null;
                int guiLeft = accessor.getX();
                int guiTop = accessor.getY();
                for (Slot slot : handledScreen.getScreenHandler().slots) {
                    int slotLeft = guiLeft + slot.x;
                    int slotTop = guiTop + slot.y;
                    if (mouseX >= slotLeft && mouseX < slotLeft + 16 &&
                            mouseY >= slotTop && mouseY < slotTop + 16) {
                        hoveredSlot = slot;
                        break;
                    }
                }

                if (hoveredSlot != null) {
                    ItemStack stack = hoveredSlot.getStack();
                    AggregatedStackComponent comp = stack.get(ModDataComponents.AGGREGATED_STACK);
                    if (comp != null && !comp.isEmpty()) {
                        ci.cancel();
                        int direction = vertical > 0 ? 1 : -1;
                        String invClassName = hoveredSlot.inventory.getClass().getName();
                        int slotIndex = hoveredSlot.getIndex();
                        ClientPlayNetworking.send(new CycleSlotPrimaryPayload(
                                handledScreen.getScreenHandler().syncId,
                                invClassName,
                                slotIndex,
                                direction
                        ));
                        return;
                    }
                }
                return;
            } else {
                // 无 GUI：切换主手聚合物品
                if (client.player == null) return;
                ItemStack mainHand = client.player.getMainHandStack();
                AggregatedStackComponent comp = mainHand.get(ModDataComponents.AGGREGATED_STACK);
                if (comp == null) return;

                ci.cancel();
                int direction = vertical > 0 ? 1 : -1;
                int newIndex = comp.primaryIndex() + direction;
                if (newIndex < 0) newIndex = comp.subItems().size() - 1;
                if (newIndex >= comp.subItems().size()) newIndex = 0;
                if (newIndex != comp.primaryIndex()) {
                    ClientPlayNetworking.send(new CyclePrimaryPayload(direction));
                }
            }
            return;
        }

        // === 装备快速切换（Tab + 滚轮） ===
        if (armorSwitchDown && client.currentScreen == null && client.player != null) {
            ci.cancel();
            int direction = vertical > 0 ? 1 : -1;
            int armorSlot = -1;
            if (net.minecraft.client.util.InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_1)) {
                armorSlot = 3;
            } else if (net.minecraft.client.util.InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_2)) {
                armorSlot = 2;
            } else if (net.minecraft.client.util.InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_3)) {
                armorSlot = 1;
            } else if (net.minecraft.client.util.InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_4)) {
                armorSlot = 0;
            }
            ClientPlayNetworking.send(new CycleArmorPrimaryPayload(armorSlot, direction));
            return;
        }
    }
}