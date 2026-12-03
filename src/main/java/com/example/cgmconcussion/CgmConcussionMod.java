package com.example.cgmconcussion;

import com.mrcrayfish.guns.event.GunFireEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;

import java.util.Locale;

@Mod("cgmconcussion")
public class CgmConcussionMod {
    public static final String MOD_ID = "cgmconcussion";

    private static int delayTicks = 0;
    private static int pendingDurationTicks = 0;
    private static float pendingAttenuation = 0.0f;

    private static int tinnitusTicksRemaining = 0;
    private static int maxTinnitusTicks = 0;
    private static float maxAttenuation = 0.0f;

    private static boolean hasSavedBaseVolume = false;
    private static float savedMasterVolume = 0.5f;

    public CgmConcussionMod() {
        MinecraftForge.EVENT_BUS.register(this);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            MinecraftForge.EVENT_BUS.register(new ClientHandler());
        }
    }

    public static void triggerConcussion(PlayerEntity shooter, ItemStack weapon, double maxDistance) {
        if (FMLEnvironment.dist != Dist.CLIENT || shooter == null) return;

        Minecraft mc = Minecraft.getInstance();
        PlayerEntity localPlayer = mc.player;
        if (localPlayer == null || localPlayer.level != shooter.level) return;

        double distance = localPlayer.distanceTo(shooter);
        if (distance > maxDistance) return;

        String regName = (weapon != null && !weapon.isEmpty() && weapon.getItem().getRegistryName() != null)
                ? weapon.getItem().getRegistryName().toString().toLowerCase(Locale.ROOT)
                : "";
        boolean isPistol = regName.contains("pistol") || regName.contains("revolver");

        int durationTicks = isPistol ? 35 : 60; // ~1.75s (1.5..2s) для пістолетів, 3s для іншого
        double factor = 1.0 - MathHelper.clamp(distance / maxDistance, 0.0, 1.0);
        float attenuation = (float) MathHelper.clamp(0.35 + factor * 0.50, 0.35, 0.85);

        // Затримка перед стартом приглушення: 2 тіки (в межах 1..3 тік)
        delayTicks = 2;
        pendingDurationTicks = Math.max(pendingDurationTicks, durationTicks);
        pendingAttenuation = Math.max(pendingAttenuation, attenuation);
    }

    public static class ClientHandler {
        @SubscribeEvent
        public void onGunFirePost(GunFireEvent.Post event) {
            if (event.getEntity() instanceof PlayerEntity) {
                PlayerEntity shooter = (PlayerEntity) event.getEntity();
                triggerConcussion(shooter, event.getStack(), 40.0);
            }
        }

        @SubscribeEvent
        public void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;

            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || mc.player == null) {
                resetAll(mc);
                return;
            }

            if (delayTicks > 0) {
                delayTicks--;
                if (delayTicks == 0 && pendingDurationTicks > 0) {
                    startMuffle(mc, pendingDurationTicks, pendingAttenuation);
                    pendingDurationTicks = 0;
                    pendingAttenuation = 0.0f;
                }
            }

            if (tinnitusTicksRemaining > 0) {
                tinnitusTicksRemaining--;
                float progress = maxTinnitusTicks > 0
                        ? (float) tinnitusTicksRemaining / (float) maxTinnitusTicks
                        : 0.0f;
                float currentAttenuation = maxAttenuation * progress;
                applyAttenuation(mc, currentAttenuation);

                if (tinnitusTicksRemaining == 0) {
                    restoreVolume(mc);
                    maxAttenuation = 0.0f;
                    maxTinnitusTicks = 0;
                }
            } else if (hasSavedBaseVolume) {
                restoreVolume(mc);
            }
        }

        private void startMuffle(Minecraft mc, int durationTicks, float attenuation) {
            if (!hasSavedBaseVolume) {
                savedMasterVolume = mc.options.getSoundSourceVolume(SoundCategory.MASTER);
                hasSavedBaseVolume = true;
            }
            if (durationTicks > tinnitusTicksRemaining) {
                tinnitusTicksRemaining = durationTicks;
                maxTinnitusTicks = durationTicks;
            }
            if (attenuation > maxAttenuation) {
                maxAttenuation = attenuation;
            }
        }

        private void applyAttenuation(Minecraft mc, float attenuation) {
            if (!hasSavedBaseVolume) {
                savedMasterVolume = mc.options.getSoundSourceVolume(SoundCategory.MASTER);
                hasSavedBaseVolume = true;
            }
            float clamped = MathHelper.clamp(attenuation, 0.0f, 0.90f);
            float targetVolume = savedMasterVolume * (1.0f - clamped);
            mc.options.setSoundCategoryVolume(SoundCategory.MASTER, targetVolume);
        }

        private void restoreVolume(Minecraft mc) {
            if (hasSavedBaseVolume) {
                mc.options.setSoundCategoryVolume(SoundCategory.MASTER, savedMasterVolume);
                hasSavedBaseVolume = false;
            }
        }

        private void resetAll(Minecraft mc) {
            delayTicks = 0;
            pendingDurationTicks = 0;
            pendingAttenuation = 0.0f;
            tinnitusTicksRemaining = 0;
            maxTinnitusTicks = 0;
            maxAttenuation = 0.0f;
            restoreVolume(mc);
        }
    }
    }
