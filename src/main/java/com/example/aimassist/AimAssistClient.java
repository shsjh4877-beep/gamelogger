package com.example.aimassist;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

public class AimAssistClient implements ClientModInitializer {

    private static final boolean SINGLEPLAYER_ONLY = true;
    private static final double RANGE = 6.0;
    private static final float MAX_ANGLE = 360f;
    private static final float SMOOTH = 0.25f;
    private static final float MISS_CHANCE = 0.25f;
    private static final float MISS_MIN = 6f;
    private static final float MISS_MAX = 14f;
    private static final int ROLL_TICKS = 12;

    private static boolean enabled = false;
    private static int rollCooldown = 0;
    private static float offYaw = 0f, offPitch = 0f;
    private static KeyBinding toggleKey;

    @Override
    public void onInitializeClient() {
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.aimassist.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_R,
                "category.aimassist"));
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null) return;

        while (toggleKey.wasPressed()) {
            enabled = !enabled;
            player.sendMessage(Text.literal("AimAssist: " + (enabled ? "ON" : "OFF")), true);
        }

        if (!enabled || client.currentScreen != null) return;
        if (SINGLEPLAYER_ONLY && !client.isInSingleplayer()) return;

        Vec3d eye = player.getEyePos();
        Vec3d bestPoint = null;
        float bestAngle = MAX_ANGLE;

        for (HostileEntity mob : client.world.getEntitiesByClass(
                HostileEntity.class,
                player.getBoundingBox().expand(RANGE),
                LivingEntity::isAlive)) {

            if (!player.canSee(mob)) continue;

            Vec3d point = mob.getBoundingBox().getCenter();
            Vec3d to = point.subtract(eye);
            if (to.length() > RANGE) continue;

            float yaw = (float) (MathHelper.atan2(to.z, to.x) * 180.0 / Math.PI) - 90f;
            float pitch = (float) -(MathHelper.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z)) * 180.0 / Math.PI);

            float dYaw = MathHelper.wrapDegrees(yaw - player.getYaw());
            float dPitch = pitch - player.getPitch();
            float angle = (float) Math.sqrt(dYaw * dYaw + dPitch * dPitch);

            if (angle < bestAngle) {
                bestAngle = angle;
                bestPoint = point;
            }
        }

        if (bestPoint == null) return;

        if (--rollCooldown <= 0) {
            rollCooldown = ROLL_TICKS;
            if (Math.random() < MISS_CHANCE) {
                float size = MISS_MIN + (float) Math.random() * (MISS_MAX - MISS_MIN);
                offYaw = (Math.random() < 0.5 ? -1 : 1) * size;
                offPitch = (Math.random() < 0.5 ? -1 : 1) * size * 0.5f;
            } else {
                offYaw = ((float) Math.random() - 0.5f) * 2f;
                offPitch = ((float) Math.random() - 0.5f) * 2f;
            }
        }

        Vec3d to = bestPoint.subtract(eye);
        float targetYaw = (float) (MathHelper.atan2(to.z, to.x) * 180.0 / Math.PI) - 90f;
        float targetPitch = (float) -(MathHelper.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z)) * 180.0 / Math.PI);

        targetYaw += offYaw;
        targetPitch += offPitch;

        float newYaw = player.getYaw() + MathHelper.wrapDegrees(targetYaw - player.getYaw()) * SMOOTH;
        float newPitch = MathHelper.clamp(
                player.getPitch() + (targetPitch - player.getPitch()) * SMOOTH, -90f, 90f);

        player.setYaw(newYaw);
        player.setPitch(newPitch);
    }
          }
