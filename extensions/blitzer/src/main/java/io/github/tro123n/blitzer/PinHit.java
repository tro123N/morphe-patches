package io.github.tro123n.blitzer;

/** Screen-space hit testing, independent of the map projection and Android drawing code. */
final class PinHit {
    private PinHit() {}

    /**
     * Maps supplies a projected centre, not the shape of its personal-place labels. Stay inside the
     * symbol's core, especially at overview zoom where labels are crowded. An unknown zoom gets the
     * smallest target. A pin below its configured visibility threshold has no target at all.
     */
    static float nativeRadius(float zoom, int minimumZoom, float density) {
        if (zoom < minimumZoom) return 0;
        float dp = Float.isNaN(zoom) ? 8 : Math.max(8, Math.min(12, zoom - 4));
        return dp * density;
    }

    /** Invert drawBitmap's destination rectangle. Right and bottom are exclusive. */
    static int pixel(float coordinate, float start, float end, int size) {
        if (!(coordinate >= start && coordinate < end)) return -1;
        return Math.min(size - 1, (int) ((coordinate - start) * size / (end - start)));
    }

    /** The model's contact shadow and the badges' soft shadows are below half opacity. */
    static boolean ink(int argb) {
        return (argb >>> 24) >= 128;
    }

    // The limit is drawn separately from the bitmap only on the 3D models.
    static final float SIGN_RADIUS = .166f, SIGN_OFFSET = .308f;

    static boolean sign(float x, float y, float centreX, float top, float side) {
        float r = SIGN_RADIUS * side;
        float dx = x - (centreX + SIGN_OFFSET * side), dy = y - (top + r);
        return dx * dx + dy * dy <= r * r;
    }
}
