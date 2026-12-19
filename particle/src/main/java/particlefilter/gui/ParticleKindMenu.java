package particlefilter.gui;

import filtercore.api.Core;
import filtercore.api.FilterKind;
import filtercore.api.KindMenu;
import filtercore.api.EntryPattern;
import particlefilter.filter.ParticleKey;
import particlefilter.filter.ParticlePattern;

import java.util.List;

/** How particle entries show in the menu: names, dot colors, and the Hidden page's Hide particle and Hide block. */
public final class ParticleKindMenu implements KindMenu {

    public static final ParticleKindMenu INSTANCE = new ParticleKindMenu();

    private static final AddBox ADD_BOX = new AddBox("particlefilter.hidden.input", "particlefilter.hidden.input_hint", List.of(
        new AddButton("particlefilter.hidden.add_particle", "particlefilter.hidden.add_particle.tooltip", text -> ParticlePattern.typedEntry(text, false)),
        new AddButton("particlefilter.hidden.add_block", "particlefilter.hidden.add_block.tooltip", text -> ParticlePattern.typedEntry(text, true))),
        ParticlePattern::enterEntry);

    private ParticleKindMenu() {}

    @Override
    public FilterKind kind() {
        return ParticlePattern.KIND;
    }

    @Override
    public String nameKey() {
        return "particlefilter.kind.particles";
    }

    @Override
    public String entryName(String entry) {
        return RuleNames.of(entry);
    }

    @Override
    public int entryColor(String entry) {
        return color(entry);
    }

    @Override
    public AddBox addBox() {
        return ADD_BOX;
    }

    /**
     * The dot color of a particle entry: groups of particles made from blocks ("*@minecraft:stone") like the old block
     * entries, others by whether the particle is typed.
     */
    static int color(String entry) {
        EntryPattern pattern = ParticlePattern.parse(entry);
        if (pattern != null && pattern.anyId()) return Core.COLOR_BLOCK;
        return ParticleKey.isTyped(entry) ? Core.COLOR_TYPED : Core.COLOR_UNTYPED;
    }
}
