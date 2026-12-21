package renderfilter;

import filtercore.api.Core;
import filtercore.api.FilterKind;
import filtercore.api.KindMenu;
import filtercore.api.EntryPattern;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Render Filter's kinds: block entity types and entity types, whose rendering it hides, and block entity types it
 * freezes. Entries are a type id
 * ("create:water_wheel") or "mod:*"; no source part. A zone may also hide "*", every block entity in it (owner's
 * choice: never every entity, which would make mobs invisible, and never everywhere). They are saved in Filter Core's
 * config beside every other kind's.
 */
public final class RenderKinds {

    public static final FilterKind BLOCK_ENTITY = new FilterKind("block_entity", false, false, true);
    public static final FilterKind ENTITY = new FilterKind("entity", false, false);
    /**
     * Block entity types frozen instead of hidden: drawn from a still copy of how they looked ({@link RenderFreeze}).
     * Takes the same entries as {@link #BLOCK_ENTITY}; the Scan page's Freeze/Hide button moves entries between them.
     */
    public static final FilterKind FROZEN_BLOCK_ENTITY = new FilterKind("frozen_block_entity", false, false, true);

    public static final KindMenu BLOCK_ENTITY_MENU = new Menu(BLOCK_ENTITY, "renderfilter.kind.block_entities",
        "renderfilter.rule.mod_block_entities", "renderfilter.rule.all_block_entities", RenderKinds::blockEntityName, null);
    /**
     * The Hidden page's box takes block entity types and freezes them (the safe default: nothing vanishes); the entry's
     * Freeze/Hide button switches it. One button only, beside Particle Filter's two, so the box keeps some room at the
     * menu's smallest width; entities are hidden from the Scan page.
     */
    public static final KindMenu FROZEN_BLOCK_ENTITY_MENU = new Menu(FROZEN_BLOCK_ENTITY, "renderfilter.kind.frozen_block_entities",
        "renderfilter.rule.mod_block_entities", "renderfilter.rule.all_block_entities", RenderKinds::blockEntityName,
        new KindMenu.AddBox("renderfilter.hidden.input", "renderfilter.hidden.input_hint", List.of(new KindMenu.AddButton(
            "renderfilter.hidden.add_frozen", "renderfilter.hidden.add_frozen.tooltip", RenderKinds::typedBlockEntityEntry)),
            RenderKinds::typedBlockEntityEntry));
    public static final KindMenu ENTITY_MENU = new Menu(ENTITY, "renderfilter.kind.entities",
        "renderfilter.rule.mod_entities", "renderfilter.rule.all_entities", RenderKinds::entityName, null);

    private RenderKinds() {}

    /** Every block entity type, by id. Registries are complete once the game has loaded; call after that. */
    public static Map<String, BlockEntityType<?>> blockEntityTypes() {
        return byId(BuiltInRegistries.BLOCK_ENTITY_TYPE);
    }

    /** Every entity type, by id. */
    public static Map<String, EntityType<?>> entityTypes() {
        return byId(BuiltInRegistries.ENTITY_TYPE);
    }

    private static <T> Map<String, T> byId(Registry<T> registry) {
        Map<String, T> out = new HashMap<>();
        for (ResourceLocation id : registry.keySet()) out.put(id.toString(), registry.get(id));
        return out;
    }

    /**
     * [text] typed in the Hidden page's box as a block entity entry for everywhere: a type id or "mod:*"; null if it is
     * neither ("*" is for zones only).
     */
    static String typedBlockEntityEntry(String text) {
        EntryPattern pattern = EntryPattern.parse(FROZEN_BLOCK_ENTITY, text.trim());
        return pattern == null || pattern.isZoneOnly() ? null : pattern.toString();
    }

    /** A block entity type's name: the name of the block with the same id (most mods name them alike), else its id. */
    static String blockEntityName(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location != null && BuiltInRegistries.BLOCK.containsKey(location)) return BuiltInRegistries.BLOCK.get(location).getName().getString();
        return id;
    }

    /** An entity type's name as the game shows it ("Zombie"), else its id. */
    static String entityName(String id) {
        return EntityType.byString(id).map(type -> type.getDescription().getString()).orElse(id);
    }

    /**
     * One render kind in the menu: entries by the type's name, "All Create block entities" for a mod's, "All block
     * entities" for "*".
     */
    private record Menu(FilterKind kind, String nameKey, String modGroupKey, String allKey, Function<String, String> typeName,
                        AddBox addBox) implements KindMenu {

        @Override
        public String entryName(String entry) {
            EntryPattern pattern = EntryPattern.parse(kind, entry);
            if (pattern == null) return entry;
            if (pattern.isZoneOnly()) return Component.translatable(allKey).getString();
            String namespace = pattern.idNamespace();
            if (namespace != null) return Component.translatable(modGroupKey, Core.modName(namespace)).getString();
            return typeName.apply(pattern.id());
        }

        @Override
        public int entryColor(String entry) {
            EntryPattern pattern = EntryPattern.parse(kind, entry);
            return pattern != null && (pattern.idNamespace() != null || pattern.isZoneOnly()) ? Core.COLOR_BLOCK : Core.COLOR_TYPED;
        }
    }
}
