package io.github.tro123n.blitzer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** Reproducible, generated scenarios. Run separately with bash tests/run.sh RadarBenchmark. */
public final class RadarBenchmark {
    private enum Pattern { RARE, PER_SITE, WEEKDAY, CHANGE }

    private static double rate(Pattern pattern, int day, int slot, int site) {
        switch (pattern) {
            case RARE: return .02;
            case PER_SITE: return .01 + .3 * site / 80.;
            case WEEKDAY: return .01 + (day % 7 <= 4 && slot == 2 ? .4 : 0);
            case CHANGE: return day < 350 ? (slot == 1 ? .5 : .03) : .10;
            default: throw new AssertionError(pattern);
        }
    }

    public static void main(String[] args) {
        for (Pattern pattern : Pattern.values()) {
            RadarModel m = new RadarModel();
            Random rnd = new Random(91);
            for (int day = 0; day < 700; day++) {
                for (int slot = 0; slot < 6; slot++) {
                    List<RadarModel.Hit> hits = new ArrayList<>();
                    for (int site = 0; site < 80; site++) {
                        if (rnd.nextDouble() < rate(pattern, day, slot, site)) {
                            long id = 10000L * day + 100 * slot + site;
                            hits.add(new RadarModel.Hit(51.5 + site * .00055, 6.70, id, 1, 90, true));
                        }
                    }
                    m.ingest(RadarTest.at(day, slot * 4), 51.5, 6.7, hits, true);
                }
            }
            System.out.printf(Locale.ROOT,
                    "Synthetic %s n=%d Brier=%.6f baseline=%.6f context=%.6f ECE=%.4f blend=%.3f%n",
                    pattern, m.evaluations, m.actualLoss / m.evaluations, m.baseLoss / m.evaluations,
                    m.contextLoss / m.evaluations, m.calibrationError(), m.blend());
        }
    }
}
