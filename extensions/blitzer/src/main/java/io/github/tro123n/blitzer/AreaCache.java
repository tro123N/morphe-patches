package io.github.tro123n.blitzer;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded, access-ordered map answers. Keys never own locks: panning must not grow a lock table. */
final class AreaCache {
    private AreaCache() {}

    static <K, V> Map<K, V> lru(int limit) {
        return Collections.synchronizedMap(new LinkedHashMap<K, V>(16, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<K, V> first) {
                return size() > limit;
            }
        });
    }

    static final class Locks {
        private final Object[] locks = new Object[32];
        Locks() {
            for (int i = 0; i < locks.length; i++) locks[i] = new Object();
        }
        Object forKey(Object key) {
            int hash = key.hashCode();
            return locks[(hash ^ (hash >>> 16)) & (locks.length - 1)];
        }
    }
}
