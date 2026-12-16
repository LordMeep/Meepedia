package de.lordmeep.meepedia.data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.item.Item;

/** Welche Entities als Mob eine Seite bekommen, und ihre Grundwerte. */
public final class Mobs {
    private Mobs() {}

    /** Ein Mob: alles, was ein Spawn-Ei hat (so landen Boote, Pfeile, Rüstungsständer usw. nicht in der Liste). */
    public static boolean isMob(EntityType<?> t) {
        return egg(t) != null;
    }

    public static Item egg(EntityType<?> t) {
        Identifier k = BuiltInRegistries.ENTITY_TYPE.getKey(t);
        Identifier e = Identifier.fromNamespaceAndPath(k.getNamespace(), k.getPath() + "_spawn_egg");
        return BuiltInRegistries.ITEM.getOptional(e).orElse(null);
    }

    public static String id(EntityType<?> t) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(t).toString();
    }

    public static EntityType<?> type(String id) {
        Identifier i = Identifier.tryParse(id);
        return i == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(i) ? null : BuiltInRegistries.ENTITY_TYPE.getValue(i);
    }

    @SuppressWarnings("unchecked")
    public static AttributeSupplier attributes(EntityType<?> t) {
        try {
            if (!DefaultAttributes.hasSupplier(t)) return null;
            return DefaultAttributes.getSupplier((EntityType<? extends LivingEntity>) t);
        } catch (Throwable e) {
            return null;
        }
    }

    /** Gruppe für die Liste, nach der Spawn-Kategorie des Spiels. */
    public static String[] group(MobCategory c) {
        return switch (c) {
            case MONSTER -> new String[]{"monsters", "Monsters"};
            case CREATURE -> new String[]{"creatures", "Animals & creatures"};
            case AMBIENT -> new String[]{"ambient", "Ambient"};
            case WATER_CREATURE, WATER_AMBIENT, UNDERGROUND_WATER_CREATURE, AXOLOTLS -> new String[]{"water", "Water"};
            default -> new String[]{"other", "Other"};
        };
    }

    /** Name der Spawn-Kategorie, wie sie im Spiel heißt. */
    public static String categoryName(MobCategory c) {
        return switch (c) {
            case MONSTER -> "Monster";
            case CREATURE -> "Creature";
            case AMBIENT -> "Ambient";
            case AXOLOTLS -> "Axolotls";
            case UNDERGROUND_WATER_CREATURE -> "Underground water creature";
            case WATER_CREATURE -> "Water creature";
            case WATER_AMBIENT -> "Water ambient";
            default -> "Misc";
        };
    }

    public record Group(String id, String name, List<EntityType<?>> mobs) {}

    private static List<Group> cached;

    public static synchronized List<Group> groups() {
        if (cached != null) return cached;
        Map<String, Group> m = new LinkedHashMap<>();
        for (String[] g : new String[][]{{"monsters", "Monsters"}, {"creatures", "Animals & creatures"}, {"water", "Water"}, {"ambient", "Ambient"}, {"other", "Other"}})
            m.put(g[0], new Group(g[0], g[1], new ArrayList<>()));
        for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE) if (isMob(t)) m.get(group(t.getCategory())[0]).mobs().add(t);
        List<Group> out = new ArrayList<>();
        for (Group g : m.values()) {
            g.mobs().sort(java.util.Comparator.comparing(t -> Names.entity(id(t))));
            if (!g.mobs().isEmpty()) out.add(g);
        }
        cached = out;
        return out;
    }
}
