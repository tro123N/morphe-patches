package io.github.tro123n.blitzer;

/** BitChord neutral ramp for Maps' own colour tokens. Allocation-free and idempotent.
 * Matches the neutral colour stops in BitChordResources.tone. */
public final class MapsTone {
    private MapsTone() {}

    static boolean neutral(int c) {
        int r=(c>>>16)&255, g=(c>>>8)&255, b=c&255;
        return Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b))<=16;
    }

    /** Keep alpha, chromatic tokens, route lines, navigation instructions and traffic colours. */
    public static int color(int c) {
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
                : high<=232 ? 0xE5E5EA
                : high<=246 ? 0xF2F2F7
                : high<=253 ? 0xF7F7F9
                : 0xFFFFFF;
        return (c & 0xFF000000) | tone;
    }
}
