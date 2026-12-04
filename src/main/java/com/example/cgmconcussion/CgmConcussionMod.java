package com.example.cgmconcussion;

import com.mrcrayfish.guns.event.GunFireEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.SimpleSound;
import net.minecraft.client.audio.Sound;
import net.minecraft.client.audio.SoundEventAccessor;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.RegistryObject;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.Locale;

@Mod("cgmconcussion")
public class CgmConcussionMod {
    public static final String MOD_ID = "cgmconcussion";

    public static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, MOD_ID);

    public static final RegistryObject<SoundEvent> TINNITUS_SOUND = SOUND_EVENTS.register(
            "tinnitus",
            () -> new SoundEvent(new ResourceLocation(MOD_ID, "tinnitus"))
    );

    private static final float GUNSHOT_VOLUME_MULTIPLIER = 1.5f;
    private static final int RECOVERY_DURATION_TICKS = 50; // ~2.5 сек плавного відпускання

    private static int delayTicks = 0;
    private static int pendingPeakTicks = 0;

    private static int peakTicksRemaining = 0;
    private static int recoveryTicksRemaining = 0;

    // 0.0f = норма, 1.0f = максимальне оглушення ("пік")
    private static float currentMuffleIntensity = 0.0f;

    @Nullable
    private static ISound activeTinnitusSound = null;

    public CgmConcussionMod() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        SOUND_EVENTS.register(modEventBus);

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

        int peakTicks = isPistol ? 35 : 60; // ~1.75 с для пістолетів, 3 с для решти зброї

        // Затримка 2 тіки (в межах 1..3 тік)
        delayTicks = 2;
        pendingPeakTicks = Math.max(pendingPeakTicks, peakTicks);
    }

    private static boolean isGunshotSound(@Nullable ISound sound) {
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

    private static boolean isTinnitusSound(@Nullable ISound sound) {
        if (sound == null || sound.getLocation() == null) return false;
        return MOD_ID.equals(sound.getLocation().getNamespace())
                && "tinnitus".equals(sound.getLocation().getPath());
    }

    private static void playTinnitus(Minecraft mc) {
        SoundHandler soundHandler = mc.getSoundManager();
        if (activeTinnitusSound != null && soundHandler.isActive(activeTinnitusSound)) {
            return;
        }
        ISound sound = SimpleSound.forMaster(TINNITUS_SOUND.get(), 1.0f);
        activeTinnitusSound = sound;
        soundHandler.play(sound);
    }

    private static void stopTinnitus(Minecraft mc) {
        if (activeTinnitusSound != null) {
            mc.getSoundManager().stop(activeTinnitusSound);
            activeTinnitusSound = null;
        }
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
            ISound original = event.getResultSound();
            if (original == null) return;

            // Самий звук тинітусу не приглушуємо і не підсилюємо через загальний фільтр
            if (isTinnitusSound(original)) {
                return;
            }

            // Постріли завжди 150% гучності і без приглушення під час оглушення
            if (isGunshotSound(original)) {
                event.setResultSound(new BoostedGunSound(original, GUNSHOT_VOLUME_MULTIPLIER));
                return;
            }

            if (currentMuffleIntensity > 0.005f) {
                event.setResultSound(new MuffledAmbientSound(original, currentMuffleIntensity));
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
                if (delayTicks == 0 && pendingPeakTicks > 0) {
                    peakTicksRemaining = Math.max(peakTicksRemaining, pendingPeakTicks);
                    recoveryTicksRemaining = RECOVERY_DURATION_TICKS;
                    currentMuffleIntensity = 1.0f;
                    pendingPeakTicks = 0;
                    playTinnitus(mc);
                }
            }

            if (peakTicksRemaining > 0) {
                peakTicksRemaining--;
                currentMuffleIntensity = 1.0f;
            } else if (recoveryTicksRemaining > 0) {
                recoveryTicksRemaining--;
                // Плавна крива відпускання (ease-out квадратична)
                float linear = (float) recoveryTicksRemaining / (float) RECOVERY_DURATION_TICKS;
                currentMuffleIntensity = linear * linear;
                if (recoveryTicksRemaining == 0) {
                    currentMuffleIntensity = 0.0f;
                }
            } else {
                currentMuffleIntensity = 0.0f;
            }

            if (activeTinnitusSound != null && !mc.getSoundManager().isActive(activeTinnitusSound)) {
                activeTinnitusSound = null;
            }
        }

        private void resetAll(Minecraft mc) {
            delayTicks = 0;
            pendingPeakTicks = 0;
            peakTicksRemaining = 0;
            recoveryTicksRemaining = 0;
            currentMuffleIntensity = 0.0f;
            stopTinnitus(mc);
        }
    }

    private static class BoostedGunSound implements ISound {
        private final ISound delegate;
        private final float multiplier;

        public BoostedGunSound(ISound delegate, float multiplier) {
            this.delegate = delegate;
            this.multiplier = multiplier;
        }

        @Override
        public float getVolume() {
            return MathHelper.clamp(delegate.getVolume() * multiplier, 0.0f, 3.0f);
        }

        @Override
        public ResourceLocation getLocation() { return delegate.getLocation(); }

        @Nullable
        @Override
        public SoundEventAccessor resolve(SoundHandler handler) { return delegate.resolve(handler); }

        @Override
        public Sound getSound() { return delegate.getSound(); }

        @Override
        public SoundCategory getSource() { return delegate.getSource(); }

        @Override
        public boolean isLooping() { return delegate.isLooping(); }

        @Override
        public boolean isRelative() { return delegate.isRelative(); }

        @Override
        public int getDelay() { return delegate.getDelay(); }

        @Override
        public float getPitch() { return delegate.getPitch(); }

        @Override
        public double getX() { return delegate.getX(); }

        @Override
        public double getY() { return delegate.getY(); }

        @Override
        public double getZ() { return delegate.getZ(); }

        @Override
        public AttenuationType getAttenuation() { return delegate.getAttenuation(); }
    }

    private static class MuffledAmbientSound implements ISound {
        private final ISound delegate;
        private final float intensity;

        public MuffledAmbientSound(ISound delegate, float intensity) {
            this.delegate = delegate;
            this.intensity = MathHelper.clamp(intensity, 0.0f, 1.0f);
        }

        @Override
        public float getVolume() {
            // На піку (intensity = 1.0) залишаємо лише 2% (0.02f) — оточення майже не чути
            float minFactor = 0.02f;
            float factor = minFactor + (1.0f - minFactor) * (1.0f - intensity);
            return delegate.getVolume() * factor;
        }

        @Override
        public float getPitch() {
            // Знижуємо тон до 0.62x на піку для глухого ефекту "вати"
            return delegate.getPitch() * (1.0f - intensity * 0.38f);
        }

        @Override
        public ResourceLocation getLocation() { return delegate.getLocation(); }

        @Nullable
        @Override
        public SoundEventAccessor resolve(SoundHandler handler) { return delegate.resolve(handler); }

        @Override
        public Sound getSound() { return delegate.getSound(); }

        @Override
        public SoundCategory getSource() { return delegate.getSource(); }

        @Override
        public boolean isLooping() { return delegate.isLooping(); }

        @Override
        public boolean isRelative() { return delegate.isRelative(); }

        @Override
        public int getDelay() { return delegate.getDelay(); }

        @Override
        public double getX() { return delegate.getX(); }

        @Override
        public double getY() { return delegate.getY(); }

        @Override
        public double getZ() { return delegate.getZ(); }

        @Override
        public AttenuationType getAttenuation() { return delegate.getAttenuation(); }
    }
                }
