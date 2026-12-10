package io.github.tro123n.blitzer;

/** The designs' movements: their curves run as the designs' keyframes do, from where they start to where they end. */
public class MotionTest {
    public static void main(String[] args) {
        android.util.Log.QUIET = true;

        // CSS's "ease": 0 to 1, always growing, quick off the mark; its known values (cubic-bezier .25, .1, .25, 1).
        DownloadTest.check("ease: ends", CardBrain.ease(0f) == 0f && CardBrain.ease(1f) == 1f);
        DownloadTest.check("ease: outside and NaN", CardBrain.ease(-1f) == 0f && CardBrain.ease(2f) == 1f && CardBrain.ease(Float.NaN) == 0f);
        DownloadTest.check("ease at 0.5 is about 0.80: " + CardBrain.ease(0.5f), Math.abs(CardBrain.ease(0.5f) - 0.8024f) < 0.003f);
        DownloadTest.check("ease at 0.25 is about 0.41: " + CardBrain.ease(0.25f), Math.abs(CardBrain.ease(0.25f) - 0.4085f) < 0.002f);
        boolean grows = true;
        float prev = -1f;
        for (int i = 0; i <= 100; i++) {
            float v = CardBrain.ease(i / 100f);
            grows &= v >= prev - 1e-5f;
            prev = v;
        }
        DownloadTest.check("ease only grows", grows);
        // A curve that overshoots (the design's let-go): above 1 on its way, back to 1 at its end.
        float most = 0f;
        for (int i = 0; i <= 100; i++) most = Math.max(most, CardBrain.bezier(i / 100f, 0.34f, 1.56f, 0.64f, 1f));
        DownloadTest.check("overshooting bezier peaks about 1.1: " + most, most > 1.07f && most < 1.12f);
        DownloadTest.check("linear bezier is the line", Math.abs(CardBrain.bezier(0.3f, 0f, 0f, 1f, 1f) - 0.3f) < 1e-3f);
        DownloadTest.check("Material's standard curve at 0.5 is about 0.88: " + CardBrain.bezier(0.5f, 0.2f, 0f, 0f, 1f),
                Math.abs(CardBrain.bezier(0.5f, 0.2f, 0f, 0f, 1f) - 0.8778f) < 0.003f);

        // Heraustreten: 1 up to the peak at the share of time given, then its rest size; nothing past the ends.
        float rise = 336f / 588f;
        DownloadTest.check("step out starts at its size", CardBrain.stepScale(0f, rise, 1f, 1.24f, 1.16f) == 1f);
        DownloadTest.check("step out peaks at 1.24", Math.abs(CardBrain.stepScale(rise, rise, 1f, 1.24f, 1.16f) - 1.24f) < 1e-4f);
        DownloadTest.check("step out ends at 1.16", CardBrain.stepScale(1f, rise, 1f, 1.24f, 1.16f) == 1.16f);
        float top = 0f;
        for (int i = 0; i <= 200; i++) top = Math.max(top, CardBrain.stepScale(i / 200f, rise, 1f, 1.24f, 1.16f));
        DownloadTest.check("never past the peak: " + top, top <= 1.2401f);
        DownloadTest.check("from where it is (half way back in)", CardBrain.stepScale(0f, rise, 1.08f, 1.24f, 1.16f) == 1.08f);
        DownloadTest.check("NaN time: where it starts", CardBrain.stepScale(Float.NaN, rise, 1f, 1.24f, 1.16f) == 1f);
        // The row has room for the highest peak (on the motorway) and the rise: STEP_PEAK covers it.
        DownloadTest.check("room for the motorway's peak", BlitzerBanner.STEP_SCALE + 0.07f + 0.04f <= BlitzerBanner.STEP_PEAK + 1e-6f);

        // Federnd: 0.86 to 1.07 to 0.98 to 1.
        float a = CardBrain.springBack(0.4375f, 0.86f, 1f, 0.5f, 1f / 7f);
        float b = CardBrain.springBack(0.75f, 0.86f, 1f, 0.5f, 1f / 7f);
        DownloadTest.check("let go: past it to 1.07: " + a, Math.abs(a - 1.07f) < 1e-4f);
        DownloadTest.check("let go: back short to 0.98: " + b, Math.abs(b - 0.98f) < 1e-4f);
        DownloadTest.check("let go: still at 1", CardBrain.springBack(1f, 0.86f, 1f, 0.5f, 1f / 7f) == 1f
                && CardBrain.springBack(0f, 0.86f, 1f, 0.5f, 1f / 7f) == 0.86f);
        float lo = 9f, hi = 0f;
        for (int i = 0; i <= 200; i++) {
            float v = CardBrain.springBack(i / 200f, 0.86f, 1f, 0.5f, 1f / 7f);
            lo = Math.min(lo, v);
            hi = Math.max(hi, v);
        }
        DownloadTest.check("let go: between 0.86 and 1.07: " + lo + " " + hi, lo >= 0.8599f && hi <= 1.0701f);
        DownloadTest.check("a big card's small press springs as much in proportion",
                Math.abs(CardBrain.springBack(0.4375f, 0.96f, 1f, 0.5f, 1f / 7f) - 1.02f) < 1e-4f);

        // A part of a longer movement.
        DownloadTest.check("span inside", Math.abs(CardBrain.span(0.75f, 0.5f, 1f) - 0.5f) < 1e-6f);
        DownloadTest.check("span before, after, NaN", CardBrain.span(0.2f, 0.5f, 1f) == 0f && CardBrain.span(1.2f, 0.5f, 1f) == 1f
                && CardBrain.span(Float.NaN, 0.5f, 1f) == 0f);
        DownloadTest.check("span of nothing", CardBrain.span(0.5f, 0.5f, 0.5f) == 0f && CardBrain.span(0.6f, 0.5f, 0.5f) == 1f);

        if (DownloadTest.fails > 0) {
            System.out.println(DownloadTest.fails + " FAILED");
            System.exit(1);
        }
        System.out.println("ALL PASSED");
    }
}
