package de.lordmeep.meepedia;

import java.lang.reflect.Field;
import java.util.Map;

import com.mojang.blaze3d.audio.Channel;

import de.lordmeep.meepedia.page.Page;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/**
 * Spielt Sounds aus Meepedia ab. Alles läuft über die Kategorie „Interface“ (UI):
 * die wird vom Pausemenü nicht angehalten und hängt nicht an der Musik-Lautstärke.
 * Musikplatten lassen sich anhalten und fortsetzen (über den Audio-Kanal des Spiels).
 */
public final class SoundPlayer {
    private SoundPlayer() {}

    // ---------- einzelne Sounds

    private static String lastEvent;
    private static long lastAt;

    public static void playOnce(String event, float pitch, float volume) {
        Identifier id = Identifier.tryParse(event);
        if (id == null) return;
        try {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvent.createVariableRangeEvent(id), pitch, volume));
            lastEvent = event + "@" + pitch;
            lastAt = System.currentTimeMillis();
        } catch (Throwable t) {
            System.err.println("[Meepedia] Sound " + event + " ging nicht: " + t);
        }
    }

    /** 0..1, wie stark der zuletzt gespielte Knopf noch leuchtet */
    public static float glow(String event, float pitch) {
        if (lastEvent == null || !lastEvent.equals(event + "@" + pitch)) return 0;
        long t = System.currentTimeMillis() - lastAt;
        return t > 700 ? 0 : 1f - t / 700f;
    }

    public static boolean glowing() {
        return lastEvent != null && System.currentTimeMillis() - lastAt < 700;
    }

    // ---------- Musikplatte

    private static SoundInstance disc;
    private static Page.Song song;
    private static long startedAt;
    private static double before; // Sekunden vor der letzten Pause
    private static boolean paused;

    public static Page.Song song() {
        return song;
    }

    public static boolean isCurrent(Page.Song s) {
        return song != null && s != null && song.event().equals(s.event());
    }

    public static boolean isPaused() {
        return paused;
    }

    public static boolean playing() {
        return song != null && !paused;
    }

    public static double elapsed() {
        if (song == null) return 0;
        double e = before + (paused ? 0 : (System.currentTimeMillis() - startedAt) / 1000.0);
        return Math.min(e, song.seconds());
    }

    /** Play/Pause für diesen Song; ein anderer Song startet neu. */
    public static void toggle(Page.Song s) {
        if (s == null) return;
        if (isCurrent(s)) {
            if (paused) resume();
            else pause();
            return;
        }
        stop();
        Identifier id = Identifier.tryParse(s.event());
        if (id == null) return;
        try {
            disc = new SimpleSoundInstance(id, SoundSource.UI, 1f, 1f, RandomSource.create(), false, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true);
            Minecraft mc = Minecraft.getInstance();
            mc.getMusicManager().stopPlaying();
            mc.getSoundManager().play(disc);
            song = s;
            before = 0;
            startedAt = System.currentTimeMillis();
            paused = false;
        } catch (Throwable t) {
            System.err.println("[Meepedia] Platte " + s.event() + " ging nicht: " + t);
            disc = null;
            song = null;
        }
    }

    public static void restart() {
        Page.Song s = song;
        stop();
        toggle(s);
    }

    /** Kanal der pausierten Platte: das Spiel darf ihn nicht von selbst fortsetzen (siehe ChannelMixin) */
    public static volatile Channel held;

    private static void pause() {
        if (song == null || paused) return;
        before = elapsed();
        paused = true;
        channel(c -> {
            held = c;
            c.pause();
        });
    }

    private static void resume() {
        if (song == null || !paused) return;
        paused = false;
        startedAt = System.currentTimeMillis();
        channel(c -> {
            held = null;
            c.unpause();
        });
    }

    public static void stop() {
        held = null;
        if (disc != null) {
            try {
                Minecraft.getInstance().getSoundManager().stop(disc);
            } catch (Throwable ignored) {
            }
        }
        disc = null;
        song = null;
        paused = false;
        before = 0;
        hush(false);
    }

    /** MeepOS-Vibes leise, solange eine Platte läuft (pausiert: wieder an). */
    private static boolean hushed;

    private static void hush(boolean on) {
        if (on == hushed) return;
        hushed = on;
        try {
            de.lordmeep.meep.screen.Vibes.quiet("meepedia", on);
        } catch (Throwable ignored) {
        }
    }

    /** Nach dem Fortsetzen aller Töne durch das Spiel: eine pausierte Platte bleibt pausiert. */
    public static void keepPaused() {
        if (song != null && paused) channel(Channel::pause);
    }

    /** Einmal pro Bild: Ende erkennen, Menümusik fernhalten, Pause halten. */
    public static void tick() {
        hush(song != null && !paused);
        if (song == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (paused) {
            channel(Channel::pause); // das Spiel setzt beim Verlassen des Pausemenüs alle Kanäle fort
            return;
        }
        try {
            mc.getMusicManager().stopPlaying();
        } catch (Throwable ignored) {
        }
        double e = before + (System.currentTimeMillis() - startedAt) / 1000.0;
        boolean active;
        try {
            active = mc.getSoundManager().isActive(disc);
        } catch (Throwable t) {
            active = true;
        }
        if (e > song.seconds() + 1.5 || (!active && e > 3)) stop();
    }

    // ---------- Zugriff auf den Audio-Kanal

    private static Field engineField, channelsField;

    @SuppressWarnings("unchecked")
    private static void channel(java.util.function.Consumer<Channel> action) {
        if (disc == null) return;
        try {
            SoundManager sm = Minecraft.getInstance().getSoundManager();
            if (engineField == null) {
                engineField = SoundManager.class.getDeclaredField("soundEngine");
                engineField.setAccessible(true);
                channelsField = SoundEngine.class.getDeclaredField("instanceToChannel");
                channelsField.setAccessible(true);
            }
            SoundEngine engine = (SoundEngine) engineField.get(sm);
            Map<SoundInstance, ChannelAccess.ChannelHandle> map = (Map<SoundInstance, ChannelAccess.ChannelHandle>) channelsField.get(engine);
            ChannelAccess.ChannelHandle h = map.get(disc);
            if (h != null) h.execute(action);
        } catch (Throwable t) {
            System.err.println("[Meepedia] Pause/Weiter ging nicht: " + t);
        }
    }
}
