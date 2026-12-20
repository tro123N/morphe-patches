package io.github.tro123n.blitzer;

/** BitChord neutral ramp for Maps' own colour tokens. Allocation-free and idempotent.
 * Matches the neutral colour stops in BitChordResources.tone. */
public final class MapsTone {
    private MapsTone() {}

    static boolean neutral(int c) {
        int r=(c>>>16)&255, g=(c>>>8)&255, b=c&255;
        return Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b))<=16;
    }

    /** Maps' action and selected-control tokens, sampled on the reference APK, never a hue range.
     * Leave the map renderer, route strokes, blue position dot and traffic colours alone. */
    public static int color(int c) {
        switch(c & 0xFFFFFF) {
            case 0x007B8B: return c & 0xFF000000 | 0x0D0D0F;
            case 0xC0EAF4: return c & 0xFF000000 | 0xE5E5EA;
            case 0xA9DDE9: return c & 0xFF000000 | 0xF2F2F7;
            case 0x014F5A: return c & 0xFF000000 | 0x2C2C2E;
            case 0x00363E: return c & 0xFF000000 | 0x1C1C1E;
            case 0x58B9CA: return c & 0xFF000000 | 0xFFFFFF;
            case 0xBDBDC6: // lifted secondary ink
            case 0xFFF0EF: // negative message background
            case 0xF0F4F9: // info
                return c;
        }
        if(!neutral(c)) return c;
        int high=Math.max((c>>>16)&255,Math.max((c>>>8)&255,c&255));
        int tone=high<=6 ? 0x000000
                : high<=27 ? 0x0D0D0F
                : high<=43 ? 0x1C1C1E
                : high<=65 ? 0x2C2C2E
                : high<=83 ? 0x414147
                : high<=105 ? 0x55555D
                : high<=130 ? 0x6E6E73
                : high<=154 ? 0x8E8E93
                : high<=177 ? 0xA2A2AA
                : high<=210 ? 0xC5C5CE
                : high<=234 ? 0xE5E5EA
                : high<=247 ? 0xF2F2F7
                : high<=253 ? 0xF7F7F9
                : 0xFFFFFF;
        return (c & 0xFF000000) | tone;
    }
}
