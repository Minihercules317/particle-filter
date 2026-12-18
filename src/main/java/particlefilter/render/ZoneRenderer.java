package particlefilter.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
//? if <=1.20.1 {
/*import org.joml.Matrix3f;
import org.joml.Matrix4f;
*///?}
import org.joml.Vector3f;
import particlefilter.config.PfConfig;
import particlefilter.config.Zone;
import particlefilter.config.ZoneColors;

import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Outlines zones in the world, each in its own color (touching zones always differ). While a zone is being edited or
 * hovered it is drawn brighter and thicker and the others dimmer; a zone that Here would create is cyan. The open menu
 * says which as one value, {@link #outline()}. Drawn while outlines are switched on, and always while a Particle Filter
 * menu is open ({@link MenuState}). With lines to zones switched on
 * ({@link PfConfig#zoneTracers}), a line also runs from the crosshair to each zone's center, through blocks.
 */
public final class ZoneRenderer {

    /** Outlines shown while playing too, switched with a key or on the Zones page; not saved. */
    public static boolean alwaysShow = false;
    /** What the open menu makes stand out this frame; previews are drawn only while a menu is open. */
    private static Outline outline = Outline.NONE;

    public static Outline outline() {
        return outline;
    }

    public static void setOutline(Outline value) {
        outline = value;
    }

    /** Changes the outline value, e.g. {@code updateOutline(o -> o.withHighlighted(zone))}. */
    public static void updateOutline(UnaryOperator<Outline> change) {
        outline = change.apply(outline);
    }

    /** Clears every highlight and preview. */
    public static void clear() {
        outline = Outline.NONE;
    }

    private ZoneRenderer() {}

    /** Called by the loader after translucent blocks are drawn, with that stage's pose and camera. */
    public static void render(PoseStack pose, Camera camera) {
        boolean menuOpen = MenuState.isOpen();
        if (!alwaysShow && !menuOpen) return;
        var zones = PfConfig.zonesHere();
        Outline shown = outline;
        List<AABB> previews = menuOpen ? shown.previews() : List.of();
        if (zones.isEmpty() && previews.isEmpty()) return;
        Set<Zone> focus = shown.focus();
        focus.retainAll(zones);
        boolean dimOthers = !focus.isEmpty() || !previews.isEmpty();

        Vec3 cameraPos = camera.getPosition();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        pose.pushPose();
        pose.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
        for (Zone zone : zones) {
            int color = color(zone, focus, dimOthers);
            // a second line next to the first reads as thicker
            if (focus.contains(zone)) box(pose, lines, zone.box().inflate(0.02), color);
            box(pose, lines, zone.box(), color);
        }
        for (AABB previewBox : previews) {
            box(pose, lines, previewBox, ZoneColors.NEW_ZONE);
            box(pose, lines, previewBox.inflate(0.02), ZoneColors.NEW_ZONE);
        }
        buffers.endBatch(RenderType.lines());

        if (PfConfig.zoneTracers() && !zones.isEmpty()) {
            // A point just in front of the camera along the view lies under the crosshair.
            Vector3f look = camera.getLookVector();
            Vec3 start = cameraPos.add(look.x() * TRACER_START, look.y() * TRACER_START, look.z() * TRACER_START);
            VertexConsumer tracers = buffers.getBuffer(Types.TRACERS);
            for (Zone zone : zones) line(pose, tracers, start, zone.box().getCenter(), color(zone, focus, dimOthers));
            buffers.endBatch(Types.TRACERS);
        }
        pose.popPose();
    }

    /** [zone]'s color, brighter while in [focus], dimmer while [dimOthers] and it isn't. */
    private static int color(Zone zone, Set<Zone> focus, boolean dimOthers) {
        int color = ZoneColors.of(zone);
        if (focus.contains(zone)) return ZoneColors.mix(color, 0xFFFFFFFF, 0.3f);
        return dimOthers ? ZoneColors.mix(color, 0xFF000000, 0.5f) : color;
    }

    /** How far in front of the camera tracers start, in blocks: past the near clipping plane, under the crosshair. */
    private static final float TRACER_START = 0.5f;

    private static void line(PoseStack pose, VertexConsumer lines, Vec3 from, Vec3 to, int argb) {
        float r = (argb >> 16 & 0xFF) / 255f, g = (argb >> 8 & 0xFF) / 255f, b = (argb & 0xFF) / 255f;
        Vector3f normal = new Vector3f((float) (to.x - from.x), (float) (to.y - from.y), (float) (to.z - from.z));
        if (normal.lengthSquared() < 1e-6f) return;
        normal.normalize();
        //? if >1.20.1 {
        PoseStack.Pose last = pose.last();
        lines.addVertex(last, (float) from.x, (float) from.y, (float) from.z).setColor(r, g, b, 1f).setNormal(last, normal.x, normal.y, normal.z);
        lines.addVertex(last, (float) to.x, (float) to.y, (float) to.z).setColor(r, g, b, 1f).setNormal(last, normal.x, normal.y, normal.z);
        //?} else {
        /*Matrix4f matrix = pose.last().pose();
        Matrix3f normalMatrix = pose.last().normal();
        lines.vertex(matrix, (float) from.x, (float) from.y, (float) from.z).color(r, g, b, 1f).normal(normalMatrix, normal.x, normal.y, normal.z).endVertex();
        lines.vertex(matrix, (float) to.x, (float) to.y, (float) to.z).color(r, g, b, 1f).normal(normalMatrix, normal.x, normal.y, normal.z).endVertex();
        *///?}
    }

    /** Render types the game doesn't offer; a subclass, because the parts they are built from are protected. */
    private abstract static class Types extends RenderType {
        /** Lines like {@link RenderType#lines()}, but drawn over blocks instead of hidden behind them. */
        static final RenderType TRACERS = create("particlefilter_tracers", DefaultVertexFormat.POSITION_COLOR_NORMAL, VertexFormat.Mode.LINES, 256, false, false,
            CompositeState.builder()
                .setShaderState(RENDERTYPE_LINES_SHADER)
                .setLineState(new LineStateShard(OptionalDouble.empty()))
                .setLayeringState(VIEW_OFFSET_Z_LAYERING)
                .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                .setOutputState(ITEM_ENTITY_TARGET)
                .setWriteMaskState(COLOR_WRITE)
                .setCullState(NO_CULL)
                .setDepthTestState(NO_DEPTH_TEST)
                .createCompositeState(false));

        private Types(String name, VertexFormat format, VertexFormat.Mode mode, int bufferSize, boolean crumbling, boolean sort, Runnable setup, Runnable clear) {
            super(name, format, mode, bufferSize, crumbling, sort, setup, clear);
        }
    }

    private static void box(PoseStack pose, VertexConsumer lines, AABB box, int argb) {
        LevelRenderer.renderLineBox(pose, lines, box, (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f, 1.0f);
    }
}
