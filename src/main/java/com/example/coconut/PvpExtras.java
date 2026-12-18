package com.example.coconut;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Extra PvP modules: AutoPot, AutoGap, AutoShield, BowAim, TargetStrafe, EscapePearl. */
public final class PvpExtras {
    private PvpExtras() {
    }

    private static boolean enemyNear(Minecraft c, double range) {
        return Targets.nearest(c, range, true, false) != null;
    }

    /** Hotbar slot holding a splash potion whose name contains the word, or -1. Relies on English item names. */
    private static int splash(LocalPlayer p, String word) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack st = inv.getItem(i);
            if (st.is(Items.SPLASH_POTION) && st.getHoverName().getString().toLowerCase().contains(word)) return i;
        }
        return -1;
    }

    public static class AutoPot extends Feature {
        private final Setting heal = num("Heal Below (health)", 10, 1, 19, 1);
        private final Setting cooldown = num("Cooldown (ticks)", 10, 2, 40, 1);
        private final Setting needEnemy = bool("Only Near Enemies", false);
        private final Setting enemyRange = num("Enemy Range", 10, 3, 30, 1);
        private int cd;
        private int restoreSlot = -1;
        private int restoreIn;

        public AutoPot() {
            super("AutoPot", Category.COMBAT, "Throws a Splash Potion of Healing at your feet when your health is low. Needs the potion in your hotbar.");
        }

        @Override
        public void onDisable() {
            cd = 0;
            restoreSlot = -1;
        }

        @Override
        public void onTick(Minecraft c) {
            LocalPlayer p = c.player;
            if (c.gameMode == null) return;
            if (restoreSlot >= 0) {
                if (--restoreIn <= 0) {
                    p.getInventory().setSelectedSlot(restoreSlot);
                    restoreSlot = -1;
                }
                return;
            }
            if (cd > 0) {
                cd--;
                return;
            }
            if (c.screen != null || p.getHealth() > heal.value) return;
            if (needEnemy.on() && !enemyNear(c, enemyRange.value)) return;
            int slot = splash(p, "healing");
            if (slot < 0) return;
            int prev = p.getInventory().getSelectedSlot();
            p.getInventory().setSelectedSlot(slot);
            float oldPitch = p.getXRot();
            p.setXRot(90f);
            c.gameMode.useItem(p, InteractionHand.MAIN_HAND);
            p.setXRot(oldPitch);
            restoreSlot = prev;
            restoreIn = 2;
            cd = cooldown.asInt();
        }
    }

    public static class AutoGap extends Feature {
        private final Setting below = num("Eat Below (health)", 12, 1, 19, 1);
        private final Setting enchanted = bool("Prefer Enchanted", false);
        private final Setting needEnemy = bool("Only Near Enemies", false);
        private int prev = -1;
        private boolean pressing;
        private boolean sawUse;
        private int idle;

        public AutoGap() {
            super("AutoGap", Category.COMBAT, "Eats a golden apple from your hotbar when your health is low.");
        }

        private void stop(Minecraft c) {
            if (pressing) c.options.keyUse.setDown(false);
            pressing = false;
            sawUse = false;
            idle = 0;
            if (prev >= 0 && c.player != null) c.player.getInventory().setSelectedSlot(prev);
            prev = -1;
        }

        @Override
        public void onDisable() {
            stop(Minecraft.getInstance());
        }

        @Override
        public void onTick(Minecraft c) {
            LocalPlayer p = c.player;
            if (c.screen != null) {
                stop(c);
                return;
            }
            if (pressing) {
                if (p.isUsingItem()) sawUse = true;
                else if (sawUse || ++idle > 5) stop(c);
                return;
            }
            if (p.getHealth() > below.value || p.isUsingItem()) return;
            if (needEnemy.on() && !enemyNear(c, 12)) return;
            Inventory inv = p.getInventory();
            int slot = -1;
            for (int i = 0; i < 9; i++) {
                ItemStack st = inv.getItem(i);
                boolean ench = st.is(Items.ENCHANTED_GOLDEN_APPLE);
                if (!ench && !st.is(Items.GOLDEN_APPLE)) continue;
                if (slot < 0 || (enchanted.on() && ench)) slot = i;
            }
            if (slot < 0) return;
            prev = inv.getSelectedSlot();
            inv.setSelectedSlot(slot);
            c.options.keyUse.setDown(true);
            pressing = true;
        }
    }

    public static class AutoShield extends Feature {
        private final Setting range = num("Range", 4.5, 2.0, 8.0, 0.5);
        private final Setting when = mode("Block", 0, "Enemy Near", "While Recharging");
        private boolean pressing;

        public AutoShield() {
            super("AutoShield", Category.COMBAT, "Raises your shield automatically when an enemy is close. Needs a shield in a hand.");
        }

        private void release(Minecraft c) {
            if (pressing) c.options.keyUse.setDown(false);
            pressing = false;
        }

        @Override
        public void onDisable() {
            release(Minecraft.getInstance());
        }

        @Override
        public void onTick(Minecraft c) {
            LocalPlayer p = c.player;
            boolean shield = p.getOffhandItem().is(Items.SHIELD) || p.getMainHandItem().is(Items.SHIELD);
            boolean eating = p.getMainHandItem().has(DataComponents.FOOD);
            if (c.screen != null || !shield || eating) {
                release(c);
                return;
            }
            boolean want = enemyNear(c, range.value) && (when.asInt() == 0 || p.getAttackStrengthScale(0f) < 1f);
            if (want && !pressing) {
                c.options.keyUse.setDown(true);
                pressing = true;
            } else if (!want) {
                release(c);
            }
        }
    }

    public static class BowAim extends Feature {
        private final Setting range = num("Range", 60, 10, 120, 5);
        private final Setting fov = num("FOV", 60, 10, 360, 10);
        private final Setting speed = num("Rotation Speed", 25, 5, 180, 5);
        private final Setting lead = bool("Predict Movement", true);
        private final Setting autoRelease = bool("Auto Release At Full Charge", false);
        private final Setting walls = bool("Through Walls", false);

        public BowAim() {
            super("BowAim", Category.COMBAT, "While you draw a bow, aims at the target with drop and movement prediction.");
        }

        /** Height of an arrow (relative to the launch point) after travelling horizontally 'dist' blocks. */
        private static double heightAt(double v, double pitchDeg, double dist) {
            double r = Math.toRadians(pitchDeg);
            double vx = v * Math.cos(r);
            double vy = v * Math.sin(r);
            double x = 0;
            double y = 0;
            for (int i = 0; i < 300; i++) {
                double nx = x + vx;
                double ny = y + vy;
                if (nx >= dist) {
                    double t = vx <= 0 ? 0 : (dist - x) / vx;
                    return y + (ny - y) * t;
                }
                x = nx;
                y = ny;
                vx *= 0.99;
                vy = vy * 0.99 - 0.05;
            }
            return -1000;
        }

        @Override
        public void onTick(Minecraft c) {
            LocalPlayer p = c.player;
            if (c.screen != null || !p.isUsingItem() || !p.getUseItem().is(Items.BOW)) return;
            double f = p.getTicksUsingItem() / 20.0;
            double power = Math.min(1.0, (f * f + f * 2.0) / 3.0);
            if (power < 0.15) return;
            double v = power * 3.0;

            Targets.Filter flt = new Targets.Filter();
            flt.range = range.value;
            flt.players = true;
            flt.walls = walls.on();
            flt.fov = fov.value;
            flt.sort = 3;
            LivingEntity t = Targets.pick(c, flt);
            if (t == null) return;

            Vec3 eye = p.getEyePosition();
            Vec3 pos = t.getBoundingBox().getCenter();
            Vec3 perTick = new Vec3(t.getX() - t.xo, t.getY() - t.yo, t.getZ() - t.zo);
            for (int i = 0; i < 3; i++) {
                Vec3 at = lead.on() ? pos.add(perTick.scale(eye.distanceTo(pos) / Math.max(0.5, v) * 0.9)) : pos;
                pos = at;
            }
            double dx = pos.x - eye.x;
            double dz = pos.z - eye.z;
            double dist = Math.sqrt(dx * dx + dz * dz);
            double dy = pos.y - eye.y;
            double lo = -45;
            double hi = 60;
            for (int i = 0; i < 18; i++) {
                double mid = (lo + hi) / 2;
                if (heightAt(v, mid, dist) < dy) lo = mid;
                else hi = mid;
            }
            float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
            float pitch = (float) -((lo + hi) / 2);
            float step = (float) speed.value;
            float dYaw = net.minecraft.util.Mth.clamp(net.minecraft.util.Mth.wrapDegrees(yaw - p.getYRot()), -step, step);
            float dPitch = net.minecraft.util.Mth.clamp(pitch - p.getXRot(), -step, step);
            p.setYRot(p.getYRot() + dYaw);
            p.setXRot(net.minecraft.util.Mth.clamp(p.getXRot() + dPitch, -90f, 90f));

            if (autoRelease.on() && power >= 0.99 && Math.abs(yaw - p.getYRot()) < 2 && Math.abs(pitch - p.getXRot()) < 2) {
                c.options.keyUse.setDown(false);
            }
        }
    }

    public static class TargetStrafe extends Feature {
        private final Setting range = num("Range", 5.0, 2.0, 8.0, 0.5);
        private final Setting distance = num("Keep Distance", 3.0, 1.5, 5.0, 0.1);
        private final Setting speed = num("Strafe Speed", 0.22, 0.05, 0.4, 0.01);
        private final Setting holdAttack = bool("Only While Attacking", true);
        private final Setting needForward = bool("Only While Moving Forward", false);
        private int dir = 1;

        public TargetStrafe() {
            super("TargetStrafe", Category.COMBAT, "Circles around the nearest player while you fight. Flips direction when you hit a wall.");
        }

        @Override
        public void onTick(Minecraft c) {
            LocalPlayer p = c.player;
            if (c.screen != null || p.isFallFlying() || p.isInWater()) return;
            if (holdAttack.on() && !c.options.keyAttack.isDown()) return;
            if (needForward.on() && !c.options.keyUp.isDown()) return;
            LivingEntity t = Targets.nearest(c, range.value, true, false);
            if (t == null) return;
            if (p.horizontalCollision) dir = -dir;
            double dx = t.getX() - p.getX();
            double dz = t.getZ() - p.getZ();
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d < 0.01) return;
            double nx = dx / d;
            double nz = dz / d;
            double radial = Math.max(-0.12, Math.min(0.12, (d - distance.value) * 0.15));
            double sx = -nz * dir * speed.value + nx * radial;
            double sz = nx * dir * speed.value + nz * radial;
            Vec3 v = p.getDeltaMovement();
            p.setDeltaMovement(v.x * 0.5 + sx, v.y, v.z * 0.5 + sz);
        }
    }

    public static class EscapePearl extends Feature {
        private final Setting health = num("Escape Below (health)", 6, 1, 19, 1);
        private final Setting range = num("Enemy Range", 8, 3, 20, 1);
        private final Setting cooldown = num("Cooldown (ticks)", 60, 20, 200, 10);
        private final Setting pitch = num("Throw Pitch", -30, -60, 0, 5);
        private int cd;
        private int restoreSlot = -1;
        private int restoreIn;

        public EscapePearl() {
            super("EscapePearl", Category.COMBAT, "Throws an Ender Pearl away from the nearest enemy when your health is low. The landing spot is not checked, so know your terrain.");
        }

        @Override
        public void onDisable() {
            cd = 0;
            restoreSlot = -1;
        }

        @Override
        public void onTick(Minecraft c) {
            LocalPlayer p = c.player;
            if (c.gameMode == null) return;
            if (restoreSlot >= 0) {
                if (--restoreIn <= 0) {
                    p.getInventory().setSelectedSlot(restoreSlot);
                    restoreSlot = -1;
                }
                return;
            }
            if (cd > 0) {
                cd--;
                return;
            }
            if (c.screen != null || p.getHealth() > health.value) return;
            LivingEntity t = Targets.nearest(c, range.value, true, false);
            if (t == null) return;
            Inventory inv = p.getInventory();
            int slot = -1;
            for (int i = 0; i < 9; i++) {
                if (inv.getItem(i).is(Items.ENDER_PEARL)) {
                    slot = i;
                    break;
                }
            }
            if (slot < 0) return;
            int prev = inv.getSelectedSlot();
            inv.setSelectedSlot(slot);
            float oy = p.getYRot();
            float ox = p.getXRot();
            p.setYRot(Targets.yawTo(p, t.position()) + 180f);
            p.setXRot((float) pitch.value);
            c.gameMode.useItem(p, InteractionHand.MAIN_HAND);
            p.setYRot(oy);
            p.setXRot(ox);
            restoreSlot = prev;
            restoreIn = 2;
            cd = cooldown.asInt();
        }
    }
}
