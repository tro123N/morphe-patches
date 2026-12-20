package io.github.tro123n.blitzer.patches

import java.io.File

/**
 * BitChord Theme.kt neutrals and MiniPlayer / FloatingBottomBar proportions for decoded Maps
 * resources. Keep resource ids, themes, qualifiers, aliases, colour state lists and alpha. Never
 * recolour imagery, the renderer, individual route lines, warning or traffic colours.
 */
internal object BitChordResources {
    private val controls = Regex("search_?(box|bar|field|omnibox)|toolbar|top_?app_?bar|bottom_?(bar|nav|sheet)|navigation_?bar|nav_sheet|tab_?(bar|strip)|chip|dialog|button|pill|card|panel|snackbar|sheet|floating_action|fab|text_?field|search_?result|account_?(menu|sheet)|place_?(sheet|page)|directions?_?(panel|bar|header|sheet|card)|nav_(search|options|bottom|controls)|route_?(preview|options|planning|summary)|settings|saved_?place|review_?(card|sheet)|profile_?(menu|button)")
    private val neutral = Regex("(^|_)(m3|gm3|md_sys|md_theme|material|abc|surface|text|background|outline|foreground|neutral|quantum_googgrey|quantum_grey|google_grey|surfacevariant|separator|divider|toolbar|menu|scrim|dialog|list|title|subtitle|header|search|account|settings|profile|places?)(_|$)")
    private val protected = Regex("(^|_)(route(?!_(?:preview|options|planning|summary))|road|traffic|transit|incident|map_?tile|map_?style|gps|speed|maneuver|lanes?|warning|brand|logo|pin|marker|polyline|navigation_path|error|alert|danger|success|tint_ripple|disabled)(_|$)")
    private val colorEntry = Regex("""(<color\s+name="([^"]+)"[^>]*>\s*)(#[a-fA-F0-9]{6,8})(\s*</color>)""")
    private val geoItem = Regex("""(<item name="geoColor(Light|Dark)(\w+)">\s*)(#[a-fA-F0-9]{6,8})(\s*</item>)""")
    private val dimenEntry = Regex("""(<dimen\s+name="([^"]+)"[^>]*>\s*)([0-9.]+)(di?p\s*</dimen>)""")
    private val corners = Regex("""<corners\b[^>]*>""")
    private val shapeRadius = Regex("""(android:(?:radius|topLeftRadius|topRightRadius|bottomLeftRadius|bottomRightRadius)=")([\d.]+)(di?p")""")
    private val shapeColor = Regex("""(android:(?:color|solidColor|startColor|endColor)=")(#[a-fA-F0-9]{6,8})(")""")
    private val style = Regex("""<style\s+name="([^"]+)"[^>]*?(?:/>|>.*?</style>)""", RegexOption.DOT_MATCHES_ALL)
    private val corner = Regex("""(<item name="(?:android:)?(?:cornerSize[a-zA-Z]*|cornerRadius|shapeCornerSize[a-zA-Z]*)">)([0-9.]+)(di?p</item>)""")
    private val selectorColor = Regex("""(android:color=")(#[a-fA-F0-9]{6,8})(")""")
    private val directColors = Regex("""((?:android:)?(?:textColor|textColorHint|background|backgroundTint|cardBackgroundColor|strokeColor|divider)=")(#[a-fA-F0-9]{6,8})(")""")
    private val literalStyleColor = Regex("""(<item name="(?:android:)?(?:textColor|textColorPrimary|textColorSecondary|colorSurface\w*|colorOnSurface\w*|windowBackground|background|backgroundTint|statusBarColor|navigationBarColor|cardBackgroundColor)">\s*)(#[a-fA-F0-9]{6,8})(\s*</item>)""")
    private val layoutCorner = Regex("""((?:app:|android:)?(?:cardCornerRadius|cornerRadius)=")([\d.]+)(di?p")""")
    private val tracking = Regex("""(<item name="android:letterSpacing">)(-?[0-9.]+)(</item>)""")

    private fun eligible(name: String) = !protected.containsMatchIn(name) &&
        (neutral.containsMatchIn(name) || controls.containsMatchIn(name))

    // Both the legacy and the Aqua themes have a day/night resource pair AND explicit
    // Light/Dark attributes. The latter can serve night guidance inside a day activity.
    // Key by semantic role: e.g. the same blue can be an action, an info notice or a route.
    // Only the first should change. Unlisted roles and resource aliases are preserved.
    private fun geo(role: String, raw: String, night: Boolean): String {
        if (raw.length !in listOf(7, 9)) return raw
        val rgb = when (role.lowercase().replace("_", "")) {
            "surface", "surfacecontainerlowest" -> if (night) "000000" else "FFFFFF"
            "surface1", "surfacecontainerlow", "surfacecontainer", "tonalsurface" -> if (night) "0D0D0F" else "F7F7F9"
            "surface2", "surface3", "surfacecontainerhigh", "neutralcontainer" -> if (night) "1C1C1E" else "F2F2F7"
            "surface4", "surface5", "surfacebright", "surfacecontainerhighest", "surfacecontainerbold",
            "neutralcontainervariant", "surfacedim" -> if (night) "2C2C2E" else "E5E5EA"
            "onsurface", "ontonalsurface", "onsurfacetonal", "onneutralcontainer",
            "onsecondarycontainer", "onselectedcontainer" -> if (night) "FFFFFF" else "0D0D0F"
            "onsurfacevariant", "onneutralcontainervariant" -> if (night) "BDBDC6" else "55555D"
            "primary", "primarycontainer", "inversesurface" -> if (night) "FFFFFF" else "0D0D0F"
            "onprimary", "onprimarycontainer", "inverseprimary", "oninversesurface" -> if (night) "0D0D0F" else "FFFFFF"
            "secondarycontainer", "secondarycontainervariant" -> if (night) "1C1C1E" else "F2F2F7"
            "selectedcontainer" -> if (night) "2C2C2E" else "E5E5EA"
            "outlinedecorative" -> if (night) "2C2C2E" else "E5E5EA"
            "outlineinteractive" -> if (night) "55555D" else "C5C5CE"
            "constantdarkprimary", "onconstantdark" -> "FFFFFF"
            "constantdarksurface1" -> "0D0D0F"
            "constantdarkselectedcontainer" -> "2C2C2E"
            else -> return raw
        }
        return raw.dropLast(6) + rgb
    }

    /** Geo Aqua roles as compiled into Maps' Compose theme. Only known foreground,
     * surface and control colours are eligible. Error, traffic, routes, marker, star,
     * saved-list and informational colours deliberately retain their semantic roles. */
    internal fun packed(rgb: Int, day: Boolean): Int? = when (rgb) {
        0x007B8B, 0x007382, 0x002025, 0x1F1F1F -> 0x0D0D0F
        0x58B9CA, 0x9FEFFF, 0xD2F7FF -> 0xFFFFFF
        0x014F5A -> if (day) 0x0D0D0F else 0x2C2C2E
        0x00363E, 0x252B2C, 0x2D2F33, 0x31343A -> 0x1C1C1E
        0x131314 -> 0x000000
        0x1A2122, 0x161D1E, 0x292A2D -> 0x0D0D0F
        0x303637, 0x394A4E, 0x424849, 0x32363C, 0x353940, 0x393939, 0x474747 -> 0x2C2C2E
        0xD3F7FF, 0xC0EAF4, 0xE9EFF0, 0xF2F2F2 -> 0xF2F2F7
        0xA9DDE9, 0xD5E6EA, 0xE3E9EA, 0xDEE3E4 -> 0xE5E5EA
        0xEFF5F6, 0xF4FBFC -> 0xF7F7F9
        0xE3E3E3 -> if (day) 0xE5E5EA else 0xFFFFFF
        0x5E5E5E -> 0x55555D
        0xABABAB -> 0xBDBDC6
        0xC7C7C7 -> 0xC5C5CE
        else -> null
    }

    private fun tone(name: String, raw: String): String {
        if (!eligible(name) || raw.length !in listOf(7, 9)) return raw
        val rgb = raw.takeLast(6).toInt(16)
        val r = rgb shr 16
        val g = rgb shr 8 and 255
        val b = rgb and 255
        val high = maxOf(r, g, b)
        // The small set of Maps control accents is shared with MapsTone. No general desaturation.
        val accent = when (rgb) {
            0x007B8B -> "0D0D0F"
            0xC0EAF4 -> "E5E5EA"
            0xA9DDE9 -> "F2F2F7"
            0x014F5A -> "2C2C2E"
            else -> null
        }
        if (accent != null) return raw.dropLast(6) + accent
        if (high - minOf(r, g, b) > 16) return raw
        val target = when (high) {
            in 0..6 -> "000000"
            in 7..27 -> "0D0D0F"
            in 28..43 -> "1C1C1E"
            in 44..65 -> "2C2C2E"
            in 66..83 -> "414147"
            in 84..105 -> "55555D"
            in 106..130 -> "6E6E73"
            in 131..154 -> "8E8E93"
            in 155..177 -> "A2A2AA"
            in 178..210 -> "C5C5CE"
            in 211..234 -> "E5E5EA"
            in 235..247 -> "F2F2F7"
            in 248..253 -> "F7F7F9"
            else -> "FFFFFF"
        }
        return raw.dropLast(6) + target
    }

    private fun radius(name: String, value: String): String {
        val n = value.toFloatOrNull() ?: return value
        // Preserve zero (square attachments), dots, progress tracks and already circular shapes.
        if (n < 5f || n >= 32f || !eligible(name)) return value
        val target = when {
            "sheet" in name -> 30
            "search" in name || "pill" in name || "chip" in name || "button" in name || "bar" in name -> 28
            "dialog" in name -> 26
            else -> 20
        }
        return if (n < target) target.toString() else value
    }

    private fun remap(pattern: Regex, key: String, text: String) = pattern.replace(text) {
        it.groupValues[1] + tone(key, it.groupValues[2]) + it.groupValues[3]
    }

    internal fun rewrite(file: String, xml: String, kind: String = "values", night: Boolean = false): String = when (file) {
        "colors.xml" -> colorEntry.replace(xml) {
            val (lead, name, value, end) = it.destructured
            val key = name.lowercase()
            val out = if (key.startsWith("geo_sys_color_")) {
                geo(key.removePrefix("geo_sys_color_").removePrefix("aqua_"), value, night)
            } else tone(key, value)
            lead + out + end
        }
        "dimens.xml" -> dimenEntry.replace(xml) {
            val (lead, name, value, end) = it.destructured
            val key = name.lowercase()
            if ("corner" !in key && "radius" !in key) it.value else lead + radius(key, value) + end
        }
        "styles.xml" -> style.replace(geoItem.replace(xml) {
            val (lead, mode, role, raw, end) = it.destructured
            lead + geo(role, raw, mode == "Dark") + end
        }) { m ->
            val key = m.groupValues[1].lowercase().replace('.', '_')
            if (!eligible(key)) return@replace m.value
            val shaped = corner.replace(remap(literalStyleColor, key, m.value)) { it.groupValues[1] + radius(key, it.groupValues[2]) + it.groupValues[3] }
            val space = when {
                "headline" in key || "title" in key || "display" in key -> "-0.012"
                "body" in key || "label" in key -> "0.015"
                else -> return@replace shaped
            }
            tracking.replace(shaped) { it.groupValues[1] + space + it.groupValues[3] }
        }
        else -> {
            val key = file.substringBefore('.').lowercase()
            when {
                !eligible(key) || "<vector" in xml -> xml
                kind == "color" -> remap(selectorColor, key, xml)
                kind == "layout" -> layoutCorner.replace(remap(directColors, key, xml)) {
                    it.groupValues[1] + radius(key, it.groupValues[2]) + it.groupValues[3]
                }
                "<shape" in xml -> {
                    // A radial gradient or ripple radius is not a corner.
                    val shaped = corners.replace(xml) { tag ->
                        shapeRadius.replace(tag.value) {
                            it.groupValues[1] + radius(key, it.groupValues[2]) + it.groupValues[3]
                        }
                    }
                    remap(shapeColor, key, shaped)
                }
                else -> xml
            }
        }
    }

    fun apply(root: File): Int {
        var changed = 0
        val values = setOf("colors.xml", "dimens.xml", "styles.xml")
        for (dir in root.listFiles().orEmpty()) {
            if (!dir.isDirectory || "-mcc9999" in dir.name || "-mnc9999" in dir.name) continue
            val kind = dir.name.substringBefore('-')
            if (kind !in setOf("values", "drawable", "color", "layout")) continue
            for (file in dir.listFiles().orEmpty()) {
                if (!file.isFile || file.extension != "xml") continue
                if (kind == "values" && file.name !in values) continue
                if (kind != "values" && !eligible(file.nameWithoutExtension.lowercase())) continue
                val raw = file.readText()
                val out = rewrite(file.name, raw, kind, "night" in dir.name.split('-'))
                if (raw != out) {
                    file.writeText(out)
                    changed++
                }
            }
        }
        return changed
    }
}
