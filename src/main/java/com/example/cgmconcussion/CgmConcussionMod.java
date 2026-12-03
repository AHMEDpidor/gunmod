package com.example.cgmconcussion;

import com.mrcrayfish.guns.event.GunFireEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.Sound;
import net.minecraft.client.audio.SoundEventAccessor;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

@Mod("cgmconcussion")
public class CgmConcussionMod {
    public static final String MOD_ID = "cgmconcussion";

    private static final SoundCategory[] MUFFLED_CATEGORIES = {
            SoundCategory.BLOCKS,
            SoundCategory.AMBIENT,
            SoundCategory.WEATHER,
            SoundCategory.HOSTILE,
            SoundCategory.NEUTRAL,
            SoundCategory.PLAYERS,
            SoundCategory.VOICE,
            SoundCategory.MUSIC,
            SoundCategory.RECORDS
    };

    private static int delayTicks = 0;
    private static int pendingPeakTicks = 0;

    // Фаза 1: сильне оглушення ("пік")
    private static int peakTicksRemaining = 0;
    // Фаза 2: плавний відхід ефекту "вати у вухах" (~2.5 сек = 50 тіків)
    private static int recoveryTicksRemaining = 0;
    private static final int RECOVERY_DURATION_TICKS = 50;

    // Поточна сила ефекту від 0.0 (норма) до 1.0 (максимальна вата у вухах)
    private static float currentMuffleIntensity = 0.0f;

    private static boolean hasSavedVolumes = false;
    private static final Map<SoundCategory, Float> savedVolumes = new EnumMap<>(SoundCategory.class);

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

        // Пік: 35 тіків (1.75 с) для пістолетів, 60 тіків (3 с) для іншого
        int peakTicks = isPistol ? 35 : 60;

        // Затримка 2 тіки після пострілу
        delayTicks = 2;
        pendingPeakTicks = Math.max(pendingPeakTicks, peakTicks);
    }

    private static boolean isGunshotSound(ISound sound) {
        if (sound == null) return false;
        ResourceLocation loc = sound.getLocation();
        if (loc == null) return false;

        String namespace = loc.getNamespace().toLowerCase(Locale.ROOT);
        String path = loc.getPath().toLowerCase(Locale.ROOT);

        if ("cgm".equals(namespace)) {
            return path.contains("fire") || path.contains("shoot") || path.contains("gun");
        }
        return false;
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
        public void onPlaySound(PlaySoundEvent event) {
            if (currentMuffleIntensity <= 0.01f) return;

            ISound original = event.getResultSound();
            if (original == null || isGunshotSound(original)) {
                return; // Постріли залишаємо чистими та гучними
            }

            // Нові звуки під час контузії звучать глухо і низько (ефект "вати")
            event.setResultSound(new MuffledSound(original, currentMuffleIntensity));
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
                if (delayTicks == 0 && pendingPeakTicks > 0) {
                    startConcussion(mc, pendingPeakTicks);
                    pendingPeakTicks = 0;
                }
            }

            if (peakTicksRemaining > 0) {
                peakTicksRemaining--;
                currentMuffleIntensity = 1.0f;
                applyCategoryMuffle(mc, currentMuffleIntensity);

                if (peakTicksRemaining == 0) {
                    // Переходимо до фази плавного виходу з "вати"
                    recoveryTicksRemaining = RECOVERY_DURATION_TICKS;
                }
            } else if (recoveryTicksRemaining > 0) {
                recoveryTicksRemaining--;
                currentMuffleIntensity = (float) recoveryTicksRemaining / (float) RECOVERY_DURATION_TICKS;
                applyCategoryMuffle(mc, currentMuffleIntensity);

                if (recoveryTicksRemaining == 0) {
                    stopConcussion(mc);
                }
            } else if (hasSavedVolumes) {
                stopConcussion(mc);
            }
        }

        private void startConcussion(Minecraft mc, int durationTicks) {
            saveBaseVolumesIfNeeded(mc);
            peakTicksRemaining = Math.max(peakTicksRemaining, durationTicks);
            recoveryTicksRemaining = RECOVERY_DURATION_TICKS;
            currentMuffleIntensity = 1.0f;
            applyCategoryMuffle(mc, currentMuffleIntensity);
        }

        private void stopConcussion(Minecraft mc) {
            peakTicksRemaining = 0;
            recoveryTicksRemaining = 0;
            currentMuffleIntensity = 0.0f;
            restoreBaseVolumes(mc);
        }

        private void saveBaseVolumesIfNeeded(Minecraft mc) {
            if (hasSavedVolumes) return;
            savedVolumes.clear();
            for (SoundCategory category : MUFFLED_CATEGORIES) {
                savedVolumes.put(category, mc.options.getSoundSourceVolume(category));
            }
            hasSavedVolumes = true;
        }

        private void applyCategoryMuffle(Minecraft mc, float intensity) {
            saveBaseVolumesIfNeeded(mc);
            // На піку (intensity = 1.0) залишаємо 12% гучності світу (не 0%, щоб чути крізь "вату")
            // У міру спадання intensity гучність плавно повертається до 100%
            float minVolumeFactor = 0.12f;
            float factor = 1.0f - (intensity * (1.0f - minVolumeFactor));

            for (SoundCategory category : MUFFLED_CATEGORIES) {
                float base = savedVolumes.getOrDefault(category, 0.5f);
                mc.options.setSoundCategoryVolume(category, MathHelper.clamp(base * factor, 0.0f, 1.0f));
            }
        }

        private void restoreBaseVolumes(Minecraft mc) {
            if (!hasSavedVolumes) return;
            for (Map.Entry<SoundCategory, Float> entry : savedVolumes.entrySet()) {
                mc.options.setSoundCategoryVolume(entry.getKey(), entry.getValue());
            }
            savedVolumes.clear();
            hasSavedVolumes = false;
        }

        private void resetAll(Minecraft mc) {
            delayTicks = 0;
            pendingPeakTicks = 0;
            peakTicksRemaining = 0;
            recoveryTicksRemaining = 0;
            currentMuffleIntensity = 0.0f;
            restoreBaseVolumes(mc);
        }
    }

    // Обгортка для звуків: ріже високі частоти через зниження pitch та додатково приглушує гучність
    private static class MuffledSound implements ISound {
        private final ISound delegate;
        private final float intensity;

        public MuffledSound(ISound delegate, float intensity) {
            this.delegate = delegate;
            this.intensity = MathHelper.clamp(intensity, 0.0f, 1.0f);
        }

        @Override
        public ResourceLocation getLocation() {
            return delegate.getLocation();
        }

        @Nullable
        @Override
        public SoundEventAccessor resolve(SoundHandler handler) {
            return delegate.resolve(handler);
        }

        @Override
        public Sound getSound() {
            return delegate.getSound();
        }

        @Override
        public SoundCategory getSource() {
            return delegate.getSource();
        }

        @Override
        public boolean isLooping() {
            return delegate.isLooping();
        }

        @Override
        public boolean isRelative() {
            return delegate.isRelative();
        }

        @Override
        public int getDelay() {
            return delegate.getDelay();
        }

        @Override
        public float getVolume() {
            // Додатково приглушуємо нові звуки до 25% на піку
            return delegate.getVolume() * (1.0f - intensity * 0.75f);
        }

        @Override
        public float getPitch() {
            // Опускаємо висоту тону (до 0.65x на піку) — імітує зріз високих частот ("вату")
            return delegate.getPitch() * (1.0f - intensity * 0.35f);
        }

        @Override
        public double getX() {
            return delegate.getX();
        }

        @Override
        public double getY() {
            return delegate.getY();
        }

        @Override
        public double getZ() {
            return delegate.getZ();
        }

        @Override
        public AttenuationType getAttenuation() {
            return delegate.getAttenuation();
        }
    }
    }
