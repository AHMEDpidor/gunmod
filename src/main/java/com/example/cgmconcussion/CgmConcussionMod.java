package com.example.cgmconcussion;

import com.mrcrayfish.guns.event.GunFireEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;

@Mod("cgmconcussion")
public class CgmConcussionMod {
    public static final String MOD_ID = "cgmconcussion";

    private static int tinnitusTicksRemaining = 0;
    private static int maxTinnitusTicks = 0;
    private static float targetAttenuation = 0.0f;

    public CgmConcussionMod() {
        MinecraftForge.EVENT_BUS.register(this);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            MinecraftForge.EVENT_BUS.register(new ClientHandler());
        }
    }

    @SubscribeEvent
    public void onGunFire(GunFireEvent.Post event) {
        if (FMLEnvironment.dist != Dist.CLIENT) return;
        if (!(event.getEntity() instanceof PlayerEntity)) return;

        PlayerEntity shooter = (PlayerEntity) event.getEntity();
        PlayerEntity localPlayer = Minecraft.getInstance().player;
        if (localPlayer == null || localPlayer.level != shooter.level) return;

        double distance = localPlayer.distanceTo(shooter);
        double maxDistance = 24.0;
        if (distance > maxDistance) return;

        double factor = 1.0 - MathHelper.clamp(distance / maxDistance, 0.0, 1.0);
        float attenuation = (float) (0.25 + factor * 0.65);
        int durationSeconds = Math.round((float) (3.0 + factor * 7.0));
        int durationTicks = durationSeconds * 20;

        if (durationTicks > tinnitusTicksRemaining) {
            tinnitusTicksRemaining = durationTicks;
            maxTinnitusTicks = durationTicks;
        }
        if (attenuation > targetAttenuation) {
            targetAttenuation = attenuation;
        }
    }

    public static class ClientHandler {
        @SubscribeEvent
        public void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;

            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || mc.player == null) {
                if (targetAttenuation > 0.0f) {
                    restoreVolume(mc);
                    targetAttenuation = 0.0f;
                    tinnitusTicksRemaining = 0;
                }
                return;
            }

            if (tinnitusTicksRemaining > 0) {
                tinnitusTicksRemaining--;
                float progress = maxTinnitusTicks > 0
                        ? (float) tinnitusTicksRemaining / (float) maxTinnitusTicks
                        : 0.0f;
                float currentAttenuation = targetAttenuation * progress;
                applyAttenuation(mc, currentAttenuation);
            } else if (targetAttenuation > 0.0f) {
                restoreVolume(mc);
                targetAttenuation = 0.0f;
            }
        }

        private void applyAttenuation(Minecraft mc, float attenuation) {
            float clamped = MathHelper.clamp(attenuation, 0.0f, 0.90f);
            float baseMaster = mc.options.getSoundSourceVolume(SoundCategory.MASTER);
            mc.options.setSoundSourceVolume(SoundCategory.MASTER, baseMaster * (1.0f - clamped));
        }

        private void restoreVolume(Minecraft mc) {
            float current = mc.options.getSoundSourceVolume(SoundCategory.MASTER);
            if (current < 0.05f) {
                mc.options.setSoundSourceVolume(SoundCategory.MASTER, 0.5f);
            }
        }
    }
}
