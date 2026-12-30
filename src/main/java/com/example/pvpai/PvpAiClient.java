package com.example.pvpai;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.function.Predicate;

public class PvpAiClient implements ClientModInitializer {
    private static final double SEARCH_RANGE = 10.0; // ចម្ងាយចាប់ផ្ដើមរក
    private static final double NEXT_RANGE = 20.0;   // វាយស្លាប់មួយហើយ រកមួយទៀត
    private static final double LOSE_RANGE = 64.0;   // ឆ្ងាយជាងនេះ បោះបង់
    private static final double DIVE_HEIGHT = 14.0;  // កម្ពស់ពីលើសត្រូវ
    private static final int ROCKET_DELAY = 20;      // tick

    private enum State { IDLE, TAKEOFF, CLIMB, DROP }

    private static final Predicate<ItemStack> ELYTRA = s -> s.is(Items.ELYTRA);
    private static final Predicate<ItemStack> MACE = s -> s.is(Items.MACE);
    private static final Predicate<ItemStack> ROCKET = s -> s.is(Items.FIREWORK_ROCKET);
    private static final Item[] CHESTPLATES = {
        Items.NETHERITE_CHESTPLATE, Items.DIAMOND_CHESTPLATE, Items.IRON_CHESTPLATE,
        Items.CHAINMAIL_CHESTPLATE, Items.COPPER_CHESTPLATE,
        Items.GOLDEN_CHESTPLATE, Items.LEATHER_CHESTPLATE
    };
    private static final Predicate<ItemStack> CHESTPLATE = s -> {
        for (Item item : CHESTPLATES) if (s.is(item)) return true;
        return false;
    };

    private boolean enabled = false;
    private State state = State.IDLE;
    private LivingEntity target;
    private int rocketCooldown = 0;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("pvpai", "main"));
        KeyMapping toggle = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.pvpai.toggle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, category));

        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            while (toggle.consumeClick()) {
                enabled = !enabled;
                stop(mc);
                message(mc, enabled ? "PvP AI: ON" : "PvP AI: OFF");
            }
            if (enabled) tick(mc);
        });
    }

    private void tick(Minecraft mc) {
        LocalPlayer me = mc.player;
        if (me == null || mc.level == null || mc.gameMode == null || !me.isAlive()) {
            state = State.IDLE;
            target = null;
            return;
        }
        if (mc.screen != null) return; // កំពុងបើក menu
        if (rocketCooldown > 0) rocketCooldown--;

        if (state == State.IDLE) {
            if (!ready(me)) return;
            target = findTarget(mc, me, SEARCH_RANGE);
            if (target == null) return;
            state = State.TAKEOFF;
            message(mc, "គោលដៅ: " + target.getName().getString());
        }

        // វាយស្លាប់ហើយ រកគោលដៅបន្ទាប់ក្នុង 20 block
        if (target != null && target.isDeadOrDying()) {
            target = findTarget(mc, me, NEXT_RANGE);
            if (target != null) {
                mc.options.keyUp.setDown(false);
                state = State.TAKEOFF;
                message(mc, "គោលដៅបន្ទាប់: " + target.getName().getString());
            }
        }

        // គ្មានគោលដៅទៀត ចេញពីហ្គេម ឬរត់ឆ្ងាយ
        if (target == null || !target.isAlive() || target.isRemoved()
                || me.distanceTo(target) > LOSE_RANGE) {
            equipChest(mc, ELYTRA);
            stop(mc);
            message(mc, "ឈប់វាយ");
            return;
        }

        switch (state) {
            case TAKEOFF -> takeoff(mc, me);
            case CLIMB -> climb(mc, me);
            case DROP -> drop(mc, me);
            default -> { }
        }
    }

    // លក្ខខណ្ឌចាប់ផ្ដើម៖ ពាក់ Elytra កាន់ firework មាន mace និង chestplate
    private boolean ready(LocalPlayer me) {
        boolean holdingRocket = ROCKET.test(me.getMainHandItem()) || ROCKET.test(me.getOffhandItem());
        return ELYTRA.test(me.getItemBySlot(EquipmentSlot.CHEST))
                && holdingRocket
                && findSlot(me, MACE) >= 0
                && findSlot(me, CHESTPLATE) >= 0;
    }

    // គោលដៅ៖ player ឬ iron golem ដែលនៅជិតជាងគេ
    private LivingEntity findTarget(Minecraft mc, LocalPlayer me, double range) {
        LivingEntity best = null;
        double bestDist = range;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == me || !(e instanceof LivingEntity living) || !living.isAlive()
                    || me.isAlliedTo(living)) continue;
            if (living instanceof Player p) {
                if (p.isSpectator() || p.isCreative()) continue;
            } else if (living.getType() != EntityType.IRON_GOLEM) {
                continue;
            }
            double d = me.distanceTo(living);
            if (d <= bestDist) {
                best = living;
                bestDist = d;
            }
        }
        return best;
    }

    private void takeoff(Minecraft mc, LocalPlayer me) {
        if (!equipChest(mc, ELYTRA)) { stop(mc); return; }
        if (me.onGround()) {
            mc.options.keyJump.setDown(true);
            return;
        }
        mc.options.keyJump.setDown(false);
        if (!me.isFallFlying()) {
            startGlide(me);
            return;
        }
        state = State.CLIMB;
        rocketCooldown = 0;
    }

    private void climb(Minecraft mc, LocalPlayer me) {
        if (me.onGround()) { state = State.TAKEOFF; return; }
        if (!me.isFallFlying()) { startGlide(me); return; }

        double height = me.getY() - target.getY();
        double horizontal = horizontalDistance(me.position(), target.position());
        // ទស្សន៍ទាយកន្លែងដែលខ្លួននឹងទៅដល់ បន្ទាប់ពីបិទ Elytra
        Vec3 predicted = me.position().add(me.getDeltaMovement().scale(8));

        if (height >= 7 && horizontalDistance(predicted, target.position()) < 4) {
            if (equipChest(mc, CHESTPLATE)) {
                selectHotbar(mc, MACE);
                state = State.DROP;
            }
            return;
        }

        Vec3 goal = target.position().add(0, DIVE_HEIGHT, 0);
        lookAt(me, goal);
        if (height < 7 && horizontal < 8) me.setXRot(-75); // ឡើងស្ទើរត្រង់
        if (height < DIVE_HEIGHT && rocketCooldown == 0) fireRocket(mc, me);
    }

    private void drop(Minecraft mc, LocalPlayer me) {
        selectHotbar(mc, MACE);
        lookAt(me, target.getBoundingBox().getCenter());
        mc.options.keyUp.setDown(horizontalDistance(me.position(), target.position()) > 0.6);

        double reach = me.entityInteractionRange();
        boolean inReach = target.getBoundingBox().distanceToSqr(me.getEyePosition()) <= reach * reach;
        boolean falling = me.getDeltaMovement().y < -0.5;

        if (inReach && falling && me.hasLineOfSight(target)) {
            mc.gameMode.attack(me, target);
            me.swing(InteractionHand.MAIN_HAND);
            restart(mc);
            return;
        }

        double height = me.getY() - target.getY();
        boolean missed = height < -1
                || (height > 4 && horizontalDistance(me.position(), target.position()) > 7);
        if (missed || me.onGround()) restart(mc);
    }

    private void restart(Minecraft mc) {
        mc.options.keyUp.setDown(false);
        equipChest(mc, ELYTRA);
        state = State.TAKEOFF;
    }

    private void startGlide(LocalPlayer me) {
        if (me.tryToStartFallFlying()) {
            me.connection.send(new ServerboundPlayerCommandPacket(
                    me, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
        }
    }

    private void fireRocket(Minecraft mc, LocalPlayer me) {
        InteractionHand hand = InteractionHand.OFF_HAND;
        if (!ROCKET.test(me.getOffhandItem())) {
            if (!selectHotbar(mc, ROCKET)) return;
            hand = InteractionHand.MAIN_HAND;
        }
        mc.gameMode.useItem(me, hand);
        rocketCooldown = ROCKET_DELAY;
    }

    // ---------- Inventory ----------

    private int findSlot(LocalPlayer me, Predicate<ItemStack> match) {
        for (int i = 0; i < 36; i++) {
            if (match.test(me.getInventory().getItem(i))) return i;
        }
        return -1;
    }

    // រក item ហើយនាំមក hotbar បើវានៅក្នុងកាបូប
    private int toHotbar(Minecraft mc, Predicate<ItemStack> match) {
        LocalPlayer me = mc.player;
        int slot = findSlot(me, match);
        if (slot < 9) return slot; // នៅ hotbar រួចហើយ ឬ -1
        int free = 8;
        for (int i = 0; i < 9; i++) {
            ItemStack s = me.getInventory().getItem(i);
            if (s.isEmpty()) { free = i; break; }
            if (!MACE.test(s) && !ROCKET.test(s)) free = i;
        }
        swap(mc, slot, free);
        return free;
    }

    private boolean selectHotbar(Minecraft mc, Predicate<ItemStack> match) {
        int slot = toHotbar(mc, match);
        if (slot < 0) return false;
        mc.player.getInventory().setSelectedSlot(slot);
        return true;
    }

    private boolean equipChest(Minecraft mc, Predicate<ItemStack> match) {
        if (match.test(mc.player.getItemBySlot(EquipmentSlot.CHEST))) return true;
        int slot = toHotbar(mc, match);
        if (slot < 0) return false;
        swap(mc, 6, slot); // 6 = slot អាវក្រោះ
        return true;
    }

    private void swap(Minecraft mc, int menuSlot, int hotbarSlot) {
        mc.gameMode.handleInventoryMouseClick(mc.player.inventoryMenu.containerId,
                menuSlot, hotbarSlot, ClickType.SWAP, mc.player);
    }

    // ---------- Utility ----------

    private void lookAt(LocalPlayer me, Vec3 point) {
        Vec3 d = point.subtract(me.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90f;
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
        me.setYRot(yaw);
        me.setXRot(pitch);
    }

    private double horizontalDistance(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    private void stop(Minecraft mc) {
        state = State.IDLE;
        target = null;
        mc.options.keyJump.setDown(false);
        mc.options.keyUp.setDown(false);
    }

    private void message(Minecraft mc, String text) {
        if (mc.player != null) mc.player.displayClientMessage(Component.literal(text), true);
    }
}
