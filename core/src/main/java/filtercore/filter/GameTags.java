package filtercore.filter;

import filtercore.api.EntryPattern;
import filtercore.api.EntryPattern.TagCheck;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Block tags from the game's registry, remembered per block and tag until they may have changed ({@link KindRules#tagsChanged}). Nothing touches
 * the registry until a "#tag" entry is checked, so compiling rules without tag entries works without the game.
 */
final class GameTags implements TagCheck {
    private final Map<String, Boolean> known = new ConcurrentHashMap<>();

    @Override
    public boolean inTag(String blockId, String tagId) {
        return known.computeIfAbsent(blockId + "#" + tagId, k -> {
            ResourceLocation block = ResourceLocation.tryParse(blockId);
            ResourceLocation tag = ResourceLocation.tryParse(tagId);
            if (block == null || tag == null || !BuiltInRegistries.BLOCK.containsKey(block)) return false;
            return BuiltInRegistries.BLOCK.get(block).defaultBlockState().is(TagKey.create(Registries.BLOCK, tag));
        });
    }
}
