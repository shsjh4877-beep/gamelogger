package com.example.aimassist;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

public class AimAssistClient implements ClientModInitializer {

    private static final boolean SINGLEPLAYER_ONLY = false;
    private static final boolean AUTO_ATTACK = true;
    private static final double RANGE = 8.0;
    private static final float MAX_ANGLE = 360f;
    private static final float SMOOTH = 0.25f;
    private static final float MISS_CHANCE = 0.25f;
    private static final float MISS_MIN = 6f;
    private static final float MISS_MAX = 14f;
    private static final int ROLL_TICKS = 12;

    private static boolean enabled = false;
    private static boolean targetPlayers = false;
    private static int rollCooldown = 0;
    private static float offYaw = 0f, offPitch = 0f;
    private static KeyBinding toggleKey;

    @Override
    public void onInitializeClient() {
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.aimassist.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_R,
                KeyBinding.Category.create(Identifier.of("aimassist", "main"))));
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommandManager.literal("aim")
                        .executes(ctx -> { setEnabled(ctx.getSource(), !enabled); return 1; })
                        .then(ClientCommandManager.literal("on")
                                .executes(ctx -> { setEnabled(ctx.getSource(), true); return 1; }))
                        .then(ClientCommandManager.literal("off")
                                .executes(ctx -> { setEnabled(ctx.getSource(), false); return 1; }))
                        .then(ClientCommandManager.literal("players")
                                .executes(ctx -> {
                                    targetPlayers = !targetPlayers;
                                    ctx.getSource().sendFeedback(
                                            Text.literal("Players: " + (targetPlayers ? "ON" : "OFF")));
                                    return 1;
                                }))));
    }

    private static void setEnabled(FabricClientCommandSource source, boolean value) {
        enabled = value;
        source.sendFeedback(Text.literal("AimAssist: " + (enabled ? "ON" : "OFF")));
    }

    private static boolean isTarget(ClientPlayerEntity self, LivingEntity e) {
        if (e == self || !e.isAlive()) return false;
        return e instanceof HostileEntity || (targetPlayers && e instanceof PlayerEntity);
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

        if (AUTO_ATTACK) tryAttack(client, player);

        Vec3d eye = player.getEyePos();
        Vec3d bestPoint = null;
        float bestAngle = MAX_ANGLE;

        for (LivingEntity mob : client.world.getEntitiesByClass(
                LivingEntity.class,
                player.getBoundingBox().expand(RANGE),
                e -> isTarget(player, e))) {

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

    private void tryAttack(MinecraftClient client, ClientPlayerEntity player) {
        if (client.interactionManager == null) return;
        if (!(client.crosshairTarget instanceof EntityHitResult hit)) return;
        if (!(hit.getEntity() instanceof LivingEntity mob) || !isTarget(player, mob)) return;
        if (player.getAttackCooldownProgress(0.5f) < 1.0f) return;
        client.interactionManager.attackEntity(player, mob);
        player.swingHand(Hand.MAIN_HAND);
    }
}
