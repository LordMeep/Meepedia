package de.lordmeep.meepedia.page;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import de.lordmeep.meepedia.data.MeepediaIndex;
import de.lordmeep.meepedia.data.Names;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.JukeboxSong;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;

/** Sounds eines Items/Blocks aus den Spieldaten. */
public final class SoundInfo {
    private SoundInfo() {}

    /** Song der Musikplatte oder null. */
    public static Page.Song song(MeepediaIndex idx, Item item) {
        var jp = idx.components(item).get(DataComponents.JUKEBOX_PLAYABLE);
        if (jp == null) return null;
        try {
            JukeboxSong s = jp.song().value();
            String[] ta = titleArtist(s);
            return new Page.Song(Names.id(item), s.soundEvent().value().location().toString(), ta[0], ta[1], s.lengthInSeconds(), s.comparatorOutput());
        } catch (Throwable t) {
            return null;
        }
    }

    /** „C418 - 13“ → {„13“, „C418“} */
    public static String[] titleArtist(JukeboxSong s) {
        String d = s.description().getString();
        if (d.startsWith("jukebox_song.")) d = Names.pretty(d.substring(d.lastIndexOf('.') + 1));
        int dash = d.indexOf(" - ");
        return dash > 0 ? new String[]{d.substring(dash + 3).trim(), d.substring(0, dash).trim()} : new String[]{d, ""};
    }

    /** Alle Sound-Knöpfe für ein Item (und seinen Block). */
    public static List<Page.SoundBtn> buttons(MeepediaIndex idx, Item item, Block block) {
        List<Page.SoundBtn> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        var comps = idx.components(item);
        if (block != null) {
            try {
                SoundType st = block.defaultBlockState().getSoundType();
                // Tonhöhen wie im Spiel: Abbauen/Platzieren 0,8×, Schlagen 0,5×, Fallen 0,75×
                add(out, seen, "Break", st.getBreakSound(), st.getPitch() * 0.8f);
                add(out, seen, "Place", st.getPlaceSound(), st.getPitch() * 0.8f);
                add(out, seen, "Mining", st.getHitSound(), st.getPitch() * 0.5f);
                add(out, seen, "Step", st.getStepSound(), st.getPitch());
                add(out, seen, "Fall", st.getFallSound(), st.getPitch() * 0.75f);
            } catch (Throwable ignored) {
            }
        }
        try {
            var eq = comps.get(DataComponents.EQUIPPABLE);
            if (eq != null) add(out, seen, "Equip", eq.equipSound().value(), 1f);
            var co = comps.get(DataComponents.CONSUMABLE);
            if (co != null) add(out, seen, co.animation() == ItemUseAnimation.DRINK ? "Drink" : "Eat", co.sound().value(), 1f);
            if (comps.has(DataComponents.INSTRUMENT) && idx.lookup != null) {
                List<Page.SoundBtn> horns = new ArrayList<>();
                idx.lookup.lookupOrThrow(Registries.INSTRUMENT).listElements().forEach(h -> {
                    String n = h.value().description().getString();
                    if (n.startsWith("instrument.")) n = Names.pretty(h.key().identifier().getPath().replace("_goat_horn", ""));
                    horns.add(new Page.SoundBtn(n, h.value().soundEvent().value().location().toString(), 1f, 1f));
                });
                // Reihenfolge wie im Spiel (sound.0 … sound.7)
                horns.sort(java.util.Comparator.comparing(Page.SoundBtn::event));
                out.addAll(horns);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void add(List<Page.SoundBtn> out, Set<String> seen, String label, SoundEvent ev, float pitch) {
        if (ev == null) return;
        String id = ev.location().toString();
        if (id.contains("intentionally_empty") || !seen.add(label + id)) return;
        out.add(new Page.SoundBtn(label, id, pitch, 1f));
    }

    public static String time(double secs) {
        int s = (int) Math.max(0, Math.round(Math.floor(secs)));
        return s / 60 + ":" + String.format("%02d", s % 60);
    }
}
