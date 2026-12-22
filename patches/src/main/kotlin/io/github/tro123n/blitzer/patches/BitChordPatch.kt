package io.github.tro123n.blitzer.patches

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31i
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.ungoogled.patches.maps.home.HomeFragmentIdFingerprint
import java.util.logging.Logger
import org.ungoogled.patches.shared.addInstructionsAtLabel
import org.w3c.dom.Element

private val log = Logger.getLogger("modern Design")

// Shared bytecode only. Selecting just the theme does not install a location service or start Blitzer.de.
internal val mapsViews = bytecodePatch(description = "Platform views for the Maps theme and card.") {
    extendWith("extensions/tro123n-blitzer.mpe")
}

private var themeApplication: String? = null

private val bitChordSurfaces = resourcePatch(description = "modern Design surfaces, shapes and typography.") {
    execute {
        document("AndroidManifest.xml").use { manifest ->
            val app = manifest.getElementsByTagName("application").item(0) as Element
            val pkg = manifest.documentElement.getAttribute("package")
            themeApplication = app.getAttribute("android:name").takeIf(String::isNotEmpty)
                ?.let { if (it.startsWith(".")) pkg + it else it }
        }
        decode("res/values*/colors.xml", "res/values*/dimens.xml", "res/values*/styles.xml",
            "res/drawable*", "res/color*", "res/layout*")
        val changed = BitChordResources.apply(this["res"])
        if (changed > 0) log.info("modern Design: updated $changed Maps resource files")
        else log.warning("modern Design: no matching resources in this Maps build")
    }
}

@Suppress("unused")
val bitChordPatch = bytecodePatch(
    name = "modern Design",
    description = "modern Design für Google Maps in Hell und Dunkel. Gestaltet Suche, Orte, Routenplanung, " +
        "Navigation, Menüs und Dialoge mit abgestuften Flächen, Typografie und schwebender Startleiste. " +
        "Die verfügbaren Elemente hängen von der Maps-Version ab. Kartendaten und Verkehrsfarben bleiben erhalten.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MAPS, COMPATIBILITY_UNGOOGLED_MAPS)
    dependsOn(mapsViews, bitChordSurfaces)
    execute {
        runCatching { hookStart(themeApplication, "${PKG}MapsAppearance;->install(Landroid/content/Context;)V") }
            .onFailure { log.warning("modern Design: application styling unavailable: $it") }
        // Treat the home bar independently. Its absence on tablets or a new Maps release must
        // never break patching or prevent the day and night resource passes.
        runCatching { homeBar() }.onFailure { log.warning("modern Design: home bar unavailable: ${it.message}") }
    }
    finalize {
        // After optional AMOLED hooks have matched their own unmodified fingerprints.
        runCatching { composePalette() }.onFailure { log.warning("modern Design: Compose palette unavailable: $it") }
        runCatching { colourTokens() }.onFailure { log.warning("modern Design: dynamic colours unavailable: $it") }
    }
}

/** As in bearinmind's HideNavigationTabsPatch, identify the root by its binder, never by position. */
private fun BytecodePatchContext.homeBar() {
    val home = HomeFragmentIdFingerprint.classDef.type
    val binding = Fingerprint(
        filters = listOf(
            methodCall(opcode = Opcode.INVOKE_INTERFACE, parameters = listOf("Landroid/view/ViewGroup;")),
            opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
            fieldAccess(opcode = Opcode.IPUT_OBJECT, definingClass = "this", location = MatchAfterImmediately()),
        ),
        custom = { _, cls -> cls.type == home },
    ).matchAll().single()
    val ix = binding.instructionMatches
    val code = binding.method.implementation!!.instructions
    val holder = requireNotNull(code[ix[0].index].methodRef()).returnType
    val register = (code[ix[1].index] as OneRegisterInstruction).registerA
    val cls = mutableClassDefBy(holder)
    val root = cls.methods.single { !isStatic(it.accessFlags) && !AccessFlags.PRIVATE.isSet(it.accessFlags) &&
        it.parameterTypes.isEmpty() && it.returnType == "Landroid/view/View;" }
    if (cls.methods.any { it.name == "bitChordTabs" }) return
    val invoke = if (AccessFlags.INTERFACE.isSet(cls.accessFlags)) "invoke-interface" else "invoke-virtual"
    val bridge = ImmutableMethod(
        holder, "bitChordTabs", listOf(ImmutableMethodParameter(holder, null, null)), "V",
        AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, MutableMethodImplementation(2),
    ).toMutable()
    bridge.addInstructions(
        0,
        """
            if-eqz p0, :done
            $invoke { p0 }, $holder->${root.name}()Landroid/view/View;
            move-result-object v0
            invoke-static { v0 }, ${PKG}MapsAppearance;->homeTabs(Landroid/view/View;)V
            :done
            return-void
        """,
    )
    cls.methods.add(bridge)
    binding.method.addInstructions(ix.last().index + 1, "invoke-static/range { v$register .. v$register }, $holder->bitChordTabs($holder)V")
}

/**
 * Maps resolves literal, theme and resource tokens through the same (Context)int family.
 * As in bearinmind's BlackThemePatch, use the attribute resolver to identify the base. Match
 * its direct children with the same method signature. No generic Canvas or map renderer hooks.
 */
private fun BytecodePatchContext.colourTokens() {
    val attribute = Fingerprint(
        returnType = "I",
        parameters = listOf("Landroid/content/Context;"),
        filters = listOf(string("%s holds an unexpected type: %s (TypedValue.type = %d)")),
    )
    val root = requireNotNull(attribute.classDef.superclass)
    require(root != "Ljava/lang/Object;")
    val name = attribute.method.name
    val owners = mutableListOf<String>()
    classDefForEach { cls ->
        if (cls.superclass == root && cls.methods.any { it.name == name && it.returnType == "I" &&
                it.params() == listOf("Landroid/content/Context;") && it.implementation != null && !isStatic(it.accessFlags)
            }) owners += cls.type
    }
    require(owners.size in 1..36 && attribute.classDef.type in owners)
    var sites = 0
    for (owner in owners) {
        val method = mutableClassDefBy(owner).methods.single { it.name == name && it.returnType == "I" &&
            it.params() == listOf("Landroid/content/Context;") }
        val code = method.implementation?.instructions ?: continue
        val target = "${PKG}MapsTone;"
        if (code.any { it.methodRef()?.definingClass == target }) continue
        for (i in code.indices.reversed()) {
            if (code[i].opcode != Opcode.RETURN) continue
            val reg = (code[i] as OneRegisterInstruction).registerA
            method.addInstructionsAtLabel(i,
                "invoke-static/range { v$reg .. v$reg }, ${PKG}MapsTone;->color(I)I\nmove-result v$reg")
            sites++
        }
    }
    log.info("modern Design: $sites dynamic palette hooks in ${owners.size} Maps resolvers")
}


/**
 * Maps' Compose and generated day/night colour tables are initialised from packed ARGB
 * constants. They bypass both the XML resources and the per-context colour resolver.
 * Require the full Aqua signature inside a static table. Never replace an isolated
 * literal in route drawing code, third-party libraries or the map renderer.
 */
private fun BytecodePatchContext.composePalette() {
    val palettes = mutableMapOf<String, Boolean>()
    classDefForEach { cls ->
        if (cls.superclass != "Ljava/lang/Object;" || cls.instanceFields.any()) return@classDefForEach
        val init = cls.methods.firstOrNull { it.name == "<clinit>" } ?: return@classDefForEach
        val fields = cls.staticFields.toList()
        val packed = fields.count { it.type == "J" } >= 8
        val pair = fields.size == 2 && fields[0].type.startsWith("L") && fields[0].type == fields[1].type
        if (!packed && !pair) return@classDefForEach
        val code = init.implementation?.instructions ?: return@classDefForEach
        val colours = hashSetOf<Int>()
        for (i in code) {
            if (i.opcode != Opcode.CONST) continue
            val v = (i as NarrowLiteralInstruction).narrowLiteral
            if (v ushr 24 == 255) colours += v and 0xFFFFFF
        }
        val day = 0xA9DDE9 in colours && 0xC0EAF4 in colours && 0xEFF5F6 in colours
        val night = 0x00363E in colours && 0x1A2122 in colours && 0x252B2C in colours
        if (0x58B9CA !in colours || 0x014F5A !in colours || 0x002025 !in colours) return@classDefForEach
        if (packed && (day xor night) && 0x007B8B in colours || pair && night && 0x007382 in colours && 0xEFF5F6 in colours) {
            palettes[cls.type] = day
        }
    }
    require(palettes.size <= 6)
    var sites = 0
    for ((owner, day) in palettes) {
        val clinit = mutableClassDefBy(owner).methods.single { it.name == "<clinit>" }
        val impl = clinit.implementation ?: continue
        val code = impl.instructions
        for (i in code.indices) {
            val insn = code[i]
            if (insn.opcode != Opcode.CONST) continue
            val v = (insn as NarrowLiteralInstruction).narrowLiteral
            if (v ushr 24 != 255) continue
            val next = BitChordResources.packed(v and 0xFFFFFF, day) ?: continue
            // Same opcode, register, instruction width and labels.
            impl.replaceInstruction(i, BuilderInstruction31i(Opcode.CONST,
                (insn as OneRegisterInstruction).registerA, next or -0x1000000))
            sites++
        }
    }
    log.info("modern Design: $sites colour literals in ${palettes.size} Maps palette tables")
}
