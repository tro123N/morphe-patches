package io.github.tro123n.blitzer;

import java.util.PriorityQueue;
import static io.github.tro123n.blitzer.BlitzerDe.*;

/** Called with the scheduler lock held. Preserve priority and FIFO among eligible requests. */
final class DownloadQueue extends PriorityQueue<Work> {
    DownloadQueue() {
        super(64, (a, b) -> a.job.prio != b.job.prio
                ? Integer.compare(a.job.prio, b.job.prio) : Long.compare(a.seq, b.seq));
    }

    Work ready(boolean take) {
        Work first = peek();
        if (first == null || !held(first.job)) return take ? poll() : first;
        Work best = null;
        for (Work work : this) {
            if (!held(work.job) && (best == null || comparator().compare(work, best) < 0)) best = work;
        }
        if (take && best != null) remove(best);
        return best;
    }
}
