package de.lordmeep.meepedia.page;

import java.util.ArrayList;
import java.util.List;

import de.lordmeep.meepedia.data.MeepediaIndex;
import net.minecraft.world.item.Item;

/** Eine Wiki-Seite: Titel, Einleitung, Kapitel mit Bausteinen, Infobox. Wird aus dem Datenverzeichnis gebaut. */
public final class Page {

    /** Item der Seite (null bei Strukturen und Features). */
    public final Item item;
    /** Thema als Text: „item:minecraft:coal“, „structure:villages“, „feature:minecraft:amethyst_geode“ */
    public String key = "";
    /** Icon für Seiten ohne Item */
    public String icon = "box";
    public String category = "Items & blocks";
    public String title = "", lead = "";
    public final List<String> chips = new ArrayList<>();
    public final List<Section> sections = new ArrayList<>();
    /** Infobox: {Eigenschaft, Wert} */
    public final List<String[]> props = new ArrayList<>();
    public String id = "";
    /** Icon, wenn es nicht das Item selbst ist (Tränke: „minecraft:potion#minecraft:strength“) */
    public String iconId;
    /** Farbe des Icons, wenn die Seite kein Item hat (Biome: ihre Grasfarbe) */
    public Integer iconColor;

    public Page(Item item) {
        this.item = item;
    }

    /** Kapitel (level 0) oder Unterkapitel (level 1). */
    public static final class Section {
        public String num, title;
        public int level;
        public final List<Block> blocks = new ArrayList<>();
        /** wird beim Zeichnen gesetzt: Position im Artikel */
        public double y;

        public Section(String num, String title, int level) {
            this.num = num;
            this.title = title;
            this.level = level;
        }
    }

    public sealed interface Block permits Para, Recipes, BreakTable, Chips, Pills, LootRows, ItemChips, Sounds, Song, OreChart, Brew {}

    /** Brau-Schritte bis zu dieser Flasche (als kleine Braustände) */
    public record Brew(de.lordmeep.meepedia.data.Brewing.Bottle bottle) implements Block {}

    /** kleines Höhendiagramm eines Erzes mit Sprung zur Erz-Seite */
    public record OreChart(String key, String dim) implements Block {}

    /** Ein abspielbarer Sound: Beschriftung, Sound-Event-ID, Tonhöhe, Lautstärke */
    public record SoundBtn(String label, String event, float pitch, float volume) {}

    /** Reihe von Knöpfen, die je einen Sound abspielen */
    public record Sounds(List<SoundBtn> sounds) implements Block {}

    /** Musikplatte: Player mit Pause/Weiter. seconds = Länge laut Spiel */
    public record Song(String itemId, String event, String title, String artist, float seconds, int comparator) implements Block {}

    /** Items/Blöcke als Chips mit Icon, verlinkt: {Item-ID, Text} */
    public record ItemChips(List<String[]> items, int more) implements Block {}

    /** Absatz. Links: [[minecraft:coal|Coal]] */
    public record Para(String text) implements Block {}

    /** Rezepte als Raster; more = weitere, die nicht gezeigt werden. */
    /** Alle Rezepte; pageSize pro Seite, der Rest wird durchgeblättert */
    public record Recipes(List<MeepediaIndex.RecipeEntry> recipes, int pageSize) implements Block {}

    /** Abbau-Tabelle: {Werkzeug-Item-ID oder "", Name, Farbe} – Zeiten rechnet die Ansicht (wegen Efficiency). */
    public record BreakTable(float hardness, boolean needsTool, String toolTag, List<String[]> tools, String dropsText) implements Block {}

    public record Chips(List<String[]> chips) implements Block {} // {Text, Link-Thema oder null}

    public record Pills(List<String> pills) implements Block {}

    /** Loot-Zeilen: {Item-ID für das Icon oder "", Text, Menge, Chance, Link-Thema oder null}; firstHeader = Überschrift der 1. Spalte */
    public record LootRows(List<String[]> rows, String firstHeader, int more, String amountHeader, String chanceHeader) implements Block {
        public LootRows(List<String[]> rows) {
            this(rows, "WHERE", 0);
        }

        public LootRows(List<String[]> rows, String firstHeader, int more) {
            this(rows, firstHeader, more, "AMOUNT", "CHANCE");
        }
    }
}
