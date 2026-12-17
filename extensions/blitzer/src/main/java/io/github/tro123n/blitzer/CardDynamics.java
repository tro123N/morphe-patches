package io.github.tro123n.blitzer;

/** Visual timing only. Never smooth the measured distance, GPS speed or warning thresholds here. */
final class CardDynamics {
    static int horizon(boolean fold, boolean explicit, int lead) {
        return fold && !explicit ? 1000 : Math.max(1000,lead);
    }

    // A warning supersedes a preview, even for the same object. Distance changes do not.
    static boolean stayFolded(boolean alert, long id, long foldedAlert, boolean ahead, long next, long foldedAhead) {
        return alert ? id == foldedAlert : !ahead || next == foldedAhead;
    }

    /** One introduction per next report. GPS ticks, distance and ETA changes never extend it. */
    static final class DetailPeek {
        private long id;
        private long until;
        void reset() { until = 0; }
        long remaining(long next, long now) {
            if (until == 0 || id != next) {
                id = next;
                until = now + 4000;
            }
            return Math.max(0, until - now);
        }
    }

    /** Latch the entry into the last stretch, including silent entries. GPS jitter, reopening
     * Maps and alternating neighbours must not start a second pulse. A later approach can. */
    static final class CameraPulse {
        private final long[] ids = new long[16], seen = new long[16];
        private int size;

        boolean enter(long id, int glyph, boolean enabled, long now) {
            switch (glyph) {
                case Icons.CAMERA_MOBILE: case Icons.CAMERA_FIXED: case Icons.TRAILER:
                case Icons.SECTION: case Icons.RED_LIGHT: break;
                default: return false;
            }
            int oldest=0;
            for (int i=0; i<size; i++) {
                if (ids[i]==id) {
                    long previous=seen[i];
                    seen[i]=now;
                    return enabled && now-previous>90_000L;
                }
                if (seen[i]<seen[oldest]) oldest=i;
            }
            int slot=size<ids.length ? size++ : oldest;
            ids[slot]=id;
            seen[slot]=now;
            return enabled;
        }
    }

    /** Short rise followed by a much longer fade. No repeat and no instantaneous white frame. */
    static float pulse(float t) {
        return t<.16f ? smooth(t/.16f) : 1f-smooth((t-.16f)/.84f);
    }

    private CardDynamics() {}

    static float smooth(float t) {
        if (!(t > 0)) return 0f;
        if (t >= 1) return 1f;
        return t * t * (3f - 2f * t);
    }

    /** Step response of BitChord's 320 N/m, 0.72 damping-ratio spring over 360 ms. */
    static float glassSpring(float t) {
        if (!(t > 0)) return 0f;
        if (t >= 1) return 1f;
        double w = Math.sqrt(320.0) * t * 0.36, d = Math.sqrt(1 - 0.72 * 0.72);
        return (float) (1 - Math.exp(-0.72 * w) * (Math.cos(d * w) + 0.72 / d * Math.sin(d * w)));
    }

    static float pace(float kmh) {
        return smooth((kmh - 50f) / 60f);
    }

    // Reject transient GPS speed spikes. The motion profile is sampled at the beginning of each transition.
    static final class Speed {
        private float kmh;
        private long at = -1;
        void sample(float measured, long now) {
            if (!Float.isFinite(measured) || measured < 0 || measured > 320 || now <= at) return;
            if (at < 0 || now - at > 8000) kmh = measured;
            else kmh += (measured - kmh) * (1f - (float) Math.exp(-(now - at) / 1800.0));
            at = now;
        }
        float paceAt(long now) {
            if (at < 0 || now < at) return 0;
            return pace(kmh) * (1f - smooth((now - at - 3000) / 5000f));
        }
    }

    static long duration(long base, float pace) {
        return Math.max(1L, Math.round(base * (1f - 0.38f * pace)));
    }

    static long morphMs(boolean grow, boolean warning, float shape, float alpha, float pace) {
        float remaining = grow ? 1f - Math.min(shape, alpha) : Math.max(shape, alpha);
        long full = duration(grow ? (warning ? 240 : 330) : 235, pace);
        return Math.max(100, Math.round(full * Math.sqrt(Math.min(1f, Math.max(0, remaining)))));
    }

    // The light and the text arrive together on urgent opens. Ordinary opens retain the design's stagger.
    static float reveal(float time, boolean urgent) {
        return urgent ? smooth(CardBrain.span(time, 0.19f, 0.79f)) : CardBrain.ease(CardBrain.span(time, 0.5f, 0.95f));
    }

    // Weight both axes continuously. Switching the dominant axis mid-drag must not flip the stretch.
    static float stretch(float axis, float across) {
        float v2 = axis * axis + across * across;
        if (!(v2 > 0) || !Float.isFinite(v2)) return 1f;
        float gain = 0.08f * (float) Math.tanh(Math.sqrt(v2) / 3.0);
        return 1f + gain * ((axis * axis - 0.75f * across * across) / v2);
    }

    static boolean reliable(long[] fresh, long now, boolean fallback) {
        return !fallback && BlitzerDe.green(fresh, now);
    }

    static boolean covered(double checked, boolean choosing) {
        return checked == Double.POSITIVE_INFINITY || (!choosing && checked >= 1000);
    }

    // One brief explanation per failure episode, never repeated on every GPS update.
    static final class Attention {
        private long until, healthySince = -1;
        private boolean problem;
        boolean hold(int status, long now) {
            boolean bad = status == BlitzerDe.FRESH_OFFLINE || status == BlitzerDe.FRESH_LIMIT
                    || status == BlitzerDe.FRESH_PARTLY || status == BlitzerDe.FRESH_GPS;
            if (bad) {
                if (!problem) until = now + 1800;
                problem = true;
                healthySince = -1;
            } else if (status == BlitzerDe.FRESH_NOW) {
                if (healthySince < 0) healthySince = now;
                if (now - healthySince >= 15_000) problem = false;
            } else healthySince = -1;
            return problem && now < until;
        }
    }
}
