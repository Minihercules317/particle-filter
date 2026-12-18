package particlefilter.gui;

import filtercore.filter.EntryPattern;
import filtercore.gui.ModNames;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import particlefilter.filter.ParticleKey;
import particlefilter.filter.ParticlePattern;

/**
 * Names of rule entries for lists: a particle's short name, or for a group a phrase such as "All GeOre particles" or
 * "Everything made from GeOre blocks", with mods and blocks by their display names.
 */
public final class RuleNames {

    private RuleNames() {}

    /** How [entry] reads in a list. Entries that aren't valid patterns are shown as written. */
    public static String of(String entry) {
        EntryPattern pattern = ParticlePattern.parse(entry);
        if (pattern == null || pattern.isExact()) return ParticleKey.displayName(pattern == null ? entry : pattern.toString());
        if (pattern.source() == null) return Component.translatable("particlefilter.rule.mod_particles", ModNames.of(pattern.idNamespace())).getString();
        return Component.translatable("particlefilter.rule.made_from", particlePart(pattern), blockPart(pattern)).getString();
    }

    /** True if [entry] stands for a group of particles rather than one. */
    public static boolean isGroup(String entry) {
        EntryPattern pattern = ParticlePattern.parse(entry);
        return pattern != null && !pattern.isExact();
    }

    private static String particlePart(EntryPattern pattern) {
        if (pattern.anyId()) return Component.translatable("particlefilter.rule.everything").getString();
        String namespace = pattern.idNamespace();
        if (namespace != null) return Component.translatable("particlefilter.rule.mod_part", ModNames.of(namespace)).getString();
        return ParticleKey.displayName(pattern.id());
    }

    private static String blockPart(EntryPattern pattern) {
        String tag = pattern.sourceTag();
        if (tag != null) return Component.translatable("particlefilter.rule.tag_part", "#" + tag).getString();
        String namespace = pattern.sourceNamespace();
        if (namespace != null) return Component.translatable("particlefilter.rule.mod_blocks_part", ModNames.of(namespace)).getString();
        return blockName(pattern.source());
    }

    /** A block's display name ("Stone"), or its id if no such block is loaded. */
    public static String blockName(String blockId) {
        ResourceLocation id = ResourceLocation.tryParse(blockId);
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return blockId;
        return BuiltInRegistries.BLOCK.get(id).getName().getString();
    }
}
