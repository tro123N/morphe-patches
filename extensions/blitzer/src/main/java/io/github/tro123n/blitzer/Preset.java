package io.github.tro123n.blitzer;

import android.content.SharedPreferences;

/**
 * User choices for a new installation. App.migrate writes them once, before the first settings read and
 * the setup wizard. Session identifiers, download state and migration markers belong to the device.
 */
final class Preset {
    private Preset() {}

    static void install(SharedPreferences.Editor e) {
        e.putBoolean(BlitzerDe.KEY_ON, true)
                .putBoolean(BlitzerDe.KEY_MAP, true)
                .putInt(BlitzerDe.KEY_SHOW, BlitzerDe.SHOW_ALL)
                .putInt(BlitzerDe.KEY_CARD_KINDS, BlitzerDe.SHOW_ALL)
                .putInt(BlitzerDe.KEY_WARN_KINDS, BlitzerDe.SHOW_ALL)
                .putInt(BlitzerDe.KEY_HAZARDS, BlitzerDe.H_ALL)
                .putInt(BlitzerDe.KEY_CARD_HAZARDS, BlitzerDe.H_ALL)
                .putInt(BlitzerDe.KEY_WARN_HAZARDS, 0)
                .putBoolean(BlitzerDe.KEY_CHIME, false)
                .putBoolean(BlitzerDe.KEY_VOICE, true)
                .putBoolean(BlitzerDe.KEY_VIBRATE, true)
                .putBoolean(BlitzerDe.KEY_FLASH, false)
                .putBoolean(BlitzerDe.KEY_GLOW, false)
                .putBoolean(BlitzerDe.KEY_BADGE, true)
                .putInt(BlitzerDe.KEY_LEAD, 0)
                .putInt(BlitzerDe.KEY_STRETCH, 3)
                .putInt(BlitzerDe.KEY_STRETCH_COLOR, 3)
                .putBoolean(BlitzerDe.KEY_AVOID_CLOSURES, false)
                .putBoolean(BlitzerDe.KEY_AVOID_BUTTON, false)
                .putBoolean(BlitzerDe.KEY_CLOSURE_LINES, true)
                .putBoolean(BlitzerDe.KEY_SEARCH_BUTTON, true)
                .putInt(Notices.KEY, Notices.ALL)
                .putString(Notices.CUSTOM, "")
                .putBoolean(BlitzerDe.KEY_CARD_BURST, false)
                .putInt(BlitzerDe.KEY_CARD_LOOK, 1)
                .putInt(BlitzerDe.KEY_CARD_ALPHA, 3)
                .putInt(BlitzerDe.KEY_DRIVE_HOW, 0)
                .putInt(BlitzerDe.KEY_DRIVE_STYLE, 1)
                .putInt(BlitzerDe.KEY_DRIVE_BUTTON_AT, 3)
                .putBoolean(BlitzerDe.KEY_BACKGROUND, true)
                .putBoolean(BlitzerDe.KEY_SERVICE, false)
                .putBoolean(BlitzerDe.KEY_POCKET, false)
                .putBoolean(BlitzerDe.KEY_LIVE, true)
                .putBoolean(BlitzerDe.KEY_APP, true)
                .putBoolean(BlitzerDe.KEY_FALLBACK, true)
                .putBoolean(BlitzerDe.KEY_COMMENTS, true)
                .putBoolean(Messradar.SHARE, true)
                .putBoolean(Messradar.NUMBERS, true)
                .putBoolean(SpeedLimit.KEY_SHOW, false)
                .putBoolean(SpeedLimit.KEY_MAPS, false)
                .putInt(SpeedLimit.KEY_TONE, 3)
                .putBoolean(WazeAlerts.KEY_ON, false)
                .putBoolean(WazeAlerts.KEY_MAP, true)
                .putBoolean(WazeAlerts.KEY_START, false)
                .putBoolean(WazeHost.KEY_ONLY, false);
        positions(e);
    }

    private static final float MAP_TOP = 0.29545453f, NAV_TOP = 0.2579365f;

    /** Expanded card in map and guidance mode, and the optional speed limit sign. */
    static void positions(SharedPreferences.Editor e) {
        cardPosition(e);
        e.putFloat(SpeedLimit.KEY_X, 0.018081762f).putFloat(SpeedLimit.KEY_Y, 0.8322511f);
    }

    static void cardPosition(SharedPreferences.Editor e) {
        e.putFloat(BlitzerDe.KEY_CHIP_X, 1f).putFloat(BlitzerDe.KEY_CHIP_Y, MAP_TOP)
                .putFloat(BlitzerDe.KEY_CHIP_NAV_X, 1f).putFloat(BlitzerDe.KEY_CHIP_NAV_Y, NAV_TOP);
    }

    static boolean autoPosition(float x, float y, boolean navigation) {
        return x < 0 || y < 0 || (x == 1f && y == (navigation ? NAV_TOP : MAP_TOP));
    }

    static boolean defaultCardPosition(SharedPreferences p) {
        return p.getFloat(BlitzerDe.KEY_CHIP_X, -1) == 1f && p.getFloat(BlitzerDe.KEY_CHIP_Y, -1) == MAP_TOP
                && p.getFloat(BlitzerDe.KEY_CHIP_NAV_X, -1) == 1f && p.getFloat(BlitzerDe.KEY_CHIP_NAV_Y, -1) == NAV_TOP;
    }
}
