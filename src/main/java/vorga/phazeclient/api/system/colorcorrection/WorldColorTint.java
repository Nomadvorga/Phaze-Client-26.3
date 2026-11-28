package vorga.phazeclient.api.system.colorcorrection;

/**
 * One target's correction factors, resolved once per frame. Players and entities are corrected by the
 * overridden entity/item shaders, which recognise them by a shifted overlay row; everything the shader
 * cannot mark (translucent colours, block entities) has its colour corrected here. Item and block model
 * quads carry no colour that could be corrected here, so for those every target shifts the row.
 */
final class WorldColorTint {
    private static final int OPAQUE_ALPHA = 250;

    private final int overlayShift;
    private final int quadOverlayShift;
    private final float red;
    private final float green;
    private final float blue;
    private final float saturation;
    private final float brightness;
    private int lastColor;
    private int lastCorrected;

    WorldColorTint(WorldColorCorrectionController.Target target) {
        this.overlayShift = switch (target) {
            case PLAYERS -> 1 << 16;
            case ENTITIES -> 2 << 16;
            default -> 0;
        };
        this.quadOverlayShift = overlayShift != 0 ? overlayShift : 3 << 16;
        this.red = WorldColorCorrectionController.getRed(target);
        this.green = WorldColorCorrectionController.getGreen(target);
        this.blue = WorldColorCorrectionController.getBlue(target);
        this.saturation = WorldColorCorrectionController.getSaturation(target);
        this.brightness = WorldColorCorrectionController.getBrightness(target);
        this.lastColor = -1;
        this.lastCorrected = correct(-1);
    }

    boolean marks(int argb) {
        return overlayShift != 0 && (argb >>> 24) >= OPAQUE_ALPHA;
    }

    int color(int argb) {
        if (marks(argb)) {
            return argb;
        }
        // Consecutive vertices and submits mostly repeat one colour.
        if (argb != lastColor) {
            lastColor = argb;
            lastCorrected = correct(argb);
        }
        return lastCorrected;
    }

    private int correct(int argb) {
        return (argb & 0xFF000000) | WorldColorCorrectionController.applyRgbWith(
                (argb >>> 16) & 0xFF,
                (argb >>> 8) & 0xFF,
                argb & 0xFF,
                red,
                green,
                blue,
                saturation,
                brightness
        );
    }

    int overlay(int overlay, int argb) {
        return marks(argb) ? overlay + overlayShift : overlay;
    }

    int quadOverlay(int overlay) {
        return overlay + quadOverlayShift;
    }

    int markedOverlayRow(int row) {
        return row + (overlayShift >> 16);
    }
}
