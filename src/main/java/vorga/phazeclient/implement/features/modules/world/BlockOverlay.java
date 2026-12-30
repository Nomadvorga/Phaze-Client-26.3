package vorga.phazeclient.implement.features.modules.world;

import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.ColorSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SelectSetting;

public final class BlockOverlay extends Module {
    private static final BlockOverlay INSTANCE = new BlockOverlay();

    public final SectionSetting outlineSection = new SectionSetting("Outline");
    public final ColorSetting outlineColor = new ColorSetting(
            "Outline Color",
            "Color of the outline (alpha controls opacity)"
    ).value(0xFF000000)
            .popupRow();
    public final SelectSetting style = new SelectSetting(
            "Style",
            "Outline only or with a translucent face fill"
    ).value("Outline", "Filled").selected("Outline");
    public final ColorSetting fillColor = new ColorSetting(
            "Fill Color",
            "Color of the translucent face fill (Filled style only)"
    ).value(0x40FFFFFF)
            .popupRow()
            .visible(() -> "Filled".equalsIgnoreCase(style.getSelected()));

    private BlockOverlay() {
        super("block_overlay", "Block Overlay", ModuleCategory.OTHER);
        outlineColor.setFullWidth(true);
        style.setFullWidth(true);
        fillColor.setFullWidth(true);
        setup(outlineSection, outlineColor, style, fillColor);
    }

    public static BlockOverlay getInstance() {
        return INSTANCE;
    }

    @Override
    public String getDescription() {
        return "Recolor the vanilla block outline at your crosshair, optionally fill the faces";
    }

    @Override
    public String getIcon() {
        return "block_overlay.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    /** Emit a captured outline shape in camera space; this path never queries the live world. */
    public boolean writeFill(com.mojang.blaze3d.vertex.BufferBuilder output, net.minecraft.world.phys.shapes.VoxelShape shape,
                             net.minecraft.core.BlockPos position, net.minecraft.world.phys.Vec3 camera,
                             boolean shapeTranslucent, boolean passTranslucent) {
        if (!isEnabled() || !style.isSelected("Filled") || shape == null || shape.isEmpty()
                || position == null || camera == null || shapeTranslucent != passTranslucent
                || (fillColor.getColor() >>> 24) == 0) return false;
        int color = fillColor.getColor();
        shape.forAllBoxes((x1, y1, z1, x2, y2, z2) ->
                vorga.phazeclient.api.system.render.Render3DUtil.vertexBoxFill(output,
                        (float) (position.getX() + x1 - camera.x), (float) (position.getY() + y1 - camera.y),
                        (float) (position.getZ() + z1 - camera.z), (float) (position.getX() + x2 - camera.x),
                        (float) (position.getY() + y2 - camera.y), (float) (position.getZ() + z2 - camera.z), color));
        return true;
    }
}
