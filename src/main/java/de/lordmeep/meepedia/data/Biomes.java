package de.lordmeep.meepedia.data;

import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.TreeMap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.resources.Identifier;

/** Klima und Farben jedes Bioms aus den Biomdaten (Temperatur, Niederschlag, Gras-, Laub-, Wasserfarbe). */
public final class Biomes {
    public record Info(Identifier id, float temp, float downfall, boolean precipitation, int grass, int foliage, int water, Integer fog, Integer sky, boolean frozen) {
        /** Schnee statt Regen? (wie im Spiel: unter 0,15 Grad) */
        public boolean snows() {
            return precipitation && (temp < 0.15f || frozen);
        }
    }

    public final Map<Identifier, Info> all = new TreeMap<>();

    void add(Identifier id, JsonElement json) {
        if (!json.isJsonObject()) return;
        JsonObject o = json.getAsJsonObject();
        float temp = o.has("temperature") ? o.get("temperature").getAsFloat() : 0.5f;
        float down = o.has("downfall") ? o.get("downfall").getAsFloat() : 0.5f;
        boolean prec = !o.has("has_precipitation") || o.get("has_precipitation").getAsBoolean();
        boolean frozen = o.has("temperature_modifier") && o.get("temperature_modifier").getAsString().contains("frozen");
        JsonObject e = o.has("effects") && o.get("effects").isJsonObject() ? o.getAsJsonObject("effects") : new JsonObject();
        JsonObject a = o.has("attributes") && o.get("attributes").isJsonObject() ? o.getAsJsonObject("attributes") : new JsonObject();
        Integer g = color(e.get("grass_color")), f = color(e.get("foliage_color")), w = color(e.get("water_color"));
        String mod = e.has("grass_color_modifier") ? e.get("grass_color_modifier").getAsString() : "";
        int grass = g != null ? g : fromMap("grass", temp, down, 0x91bd59);
        if (g == null && mod.contains("swamp")) grass = 0x6a7039;
        if (g == null && mod.contains("dark_forest")) grass = ((grass & 0xfefefe) + 0x28340a) >> 1;
        int foliage = f != null ? f : fromMap("foliage", temp, down, 0x77ab2f);
        all.put(id, new Info(id, temp, down, prec, grass, foliage, w != null ? w : 0x3f76e4, color(a.get("minecraft:visual/fog_color")),
                color(a.get("minecraft:visual/sky_color")), frozen));
    }

    private static Integer color(JsonElement e) {
        if (e == null) return null;
        try {
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) return e.getAsInt() & 0xffffff;
            if (e.isJsonPrimitive()) {
                String s = e.getAsString();
                return Integer.parseInt(s.startsWith("#") ? s.substring(1) : s, 16) & 0xffffff;
            }
            if (e.isJsonObject() && e.getAsJsonObject().has("default")) return color(e.getAsJsonObject().get("default"));
            if (e.isJsonObject() && e.getAsJsonObject().has("argument")) return color(e.getAsJsonObject().get("argument"));
        } catch (Exception ignored) {
        }
        return null;
    }

    // ---------- Farbkarten des Spiels (grass.png / foliage.png): Farbe aus Temperatur und Niederschlag

    private static final Map<String, BufferedImage> MAPS = new java.util.HashMap<>();

    private static int fromMap(String name, float temp, float down, int fallback) {
        BufferedImage img;
        synchronized (MAPS) {
            img = MAPS.computeIfAbsent(name, k -> {
                try (var in = Biomes.class.getResourceAsStream("/assets/minecraft/textures/colormap/" + k + ".png")) {
                    return in == null ? null : javax.imageio.ImageIO.read(in);
                } catch (Exception ex) {
                    return null;
                }
            });
        }
        if (img == null) return fallback;
        double t = Math.max(0, Math.min(1, temp)), d = Math.max(0, Math.min(1, down)) * t;
        int x = (int) ((1 - t) * 255), y = (int) ((1 - d) * 255);
        x = Math.max(0, Math.min(img.getWidth() - 1, x));
        y = Math.max(0, Math.min(img.getHeight() - 1, y));
        return img.getRGB(x, y) & 0xffffff;
    }

    // ---------- Wörter fürs Klima

    public static String climate(Info i) {
        if (i.temp() < 0.15f || i.frozen()) return "Freezing";
        if (i.temp() < 0.35f) return "Cold";
        if (i.temp() < 0.9f) return "Mild";
        if (i.temp() < 1.5f) return "Warm";
        return "Hot";
    }

    public static String weather(Info i) {
        return !i.precipitation() ? "None" : i.snows() ? "Snow" : "Rain";
    }
}
