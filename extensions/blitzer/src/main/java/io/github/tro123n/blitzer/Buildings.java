package io.github.tro123n.blitzer;

import android.content.Context;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;

/** Add the native layer while Maps builds its initial selection, before it publishes the selection. */
public final class Buildings {
    private Buildings() {}

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void select(EnumSet selected, Object layer, boolean supported, Collection<?> conflicts) {
        try {
            Hooks.used(Hooks.BUILDINGS);
            if (!supported || selected.contains(layer) || !Collections.disjoint(selected, conflicts)) return;
            Context c = App.context();
            if (c != null && BlitzerDe.enabled(c) && BlitzerDe.pref(c, BlitzerDe.KEY_BUILDINGS)) selected.add(layer);
        } catch (RuntimeException e) {
            android.util.Log.w(App.TAG, "3D buildings", e);
        }
    }
}
