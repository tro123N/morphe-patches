package io.github.tro123n.blitzer.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private val logger = java.util.logging.Logger.getLogger("BlitzerPatch")

/**
 * Maps' speed limit manager (the sign beside the speedometer in navigation), handed to Limits.manager as it is made:
 * its own dump (speed limit, setting, visibility) goes into Blitzer.de's log while navigating -- why no sign shows.
 * Found by its dump's first line ("SpeedLimitManager: ").
 */
internal fun BytecodePatchContext.hookSpeedLimits() {
    runCatching { hookDisplayedLimit() }.onFailure { logger.warning("Maps speed value unavailable: $it") }
    var manager: String? = null
    mapsClassForEach { c ->
        for (m in c.methods) {
            val code = m.implementation?.instructions ?: continue
            if (code.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "SpeedLimitManager: " }) {
                if (manager != null && manager != c.type) throw PatchException("speed limits: more than one manager")
                manager = c.type
            }
        }
    }
    val type = manager ?: throw PatchException("speed limits: the speed limit manager not found")
    var n = 0
    for (init in mutableClassDefBy(type).methods.filter { it.name == "<init>" }) {
        val returns = init.implementation!!.instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }
        for (at in returns.sortedDescending()) {
            init.addInstruction(at, "invoke-static/range { p0 .. p0 }, $LIMITS->manager(Ljava/lang/Object;)V")
            n++
        }
    }
    if (n == 0) throw PatchException("speed limits: the manager's constructor does not return")
    logger.info("Blitzer.de: speed limit manager $type")
}

// Same value and units as Maps' speedometer. Independent of optional power-saving patches.
private fun BytecodePatchContext.hookDisplayedLimit() {
    val fields = mutableSetOf<FieldReference>()
    mapsClassForEach { c ->
        for (m in c.methods) {
            val code = m.implementation?.instructions ?: continue
            var field: FieldReference? = null
            var limit: FieldReference? = null
            var average = false
            for (ins in code) {
                val ref = (ins as? ReferenceInstruction)?.reference
                if (ins.opcode == Opcode.IGET && ref is FieldReference && ref.type == "I") field = ref
                when ((ref as? StringReference)?.string) {
                    "speedLimit: " -> limit = field
                    "currentAverageSpeed: " -> average = true
                }
            }
            if (average) limit?.let { fields.add(it) }
        }
    }
    val target = fields.single()
    val setters = mutableListOf<com.android.tools.smali.dexlib2.iface.Method>()
    mapsClassForEach { c ->
        for (m in c.methods) {
            if (m.returnType != "V" || m.parameterTypes.size != 2 || AccessFlags.STATIC.isSet(m.accessFlags)
                || m.parameterTypes[0].toString() != "I" || !m.parameterTypes[1].toString().startsWith("L")) continue
            if (m.implementation?.instructions?.any {
                it.opcode == Opcode.IPUT && (it as? ReferenceInstruction)?.reference == target
            } == true) setters.add(m)
        }
    }
    val setter = setters.single()
    mutableClassDefBy(setter.definingClass).methods.single {
        it.name == setter.name && it.returnType == "V" &&
            it.parameterTypes.map { t -> t.toString() } == setter.parameterTypes.map { t -> t.toString() }
    }.addInstruction(0, "invoke-static/range { p1 .. p2 }, $LIMITS->value(ILjava/lang/Object;)V")
    logger.info("Blitzer.de: Maps speed value connected")
    runCatching { hookSpeedUpdates(setter.definingClass, target, setter.parameterTypes[1].toString()) }
        .onFailure { logger.warning("Maps speed updates unavailable: $it") }
}

// The limit setter may only run on a change. Read the stored limit on every actual speed update as well.
// Resolve all fields before modifying anything. A separate static reader leaves the setter registers untouched.
private fun BytecodePatchContext.hookSpeedUpdates(owner: String, limit: FieldReference, unitType: String) {
    val clazz = mutableClassDefBy(owner)
    val speedometer = limit.definingClass
    val speed = clazz.methods.single { method ->
        method.returnType == "V" && method.parameterTypes.map { it.toString() } == listOf("F") &&
            method.implementation?.instructions?.any {
                val field = (it as? ReferenceInstruction)?.reference as? FieldReference
                it.opcode == Opcode.IPUT && field != null && field.definingClass == speedometer &&
                    field.type == "I" && field.name != limit.name
            } == true
    }
    val code = speed.implementation!!.instructions.toList()
    val store = code.indexOfLast {
        val field = (it as? ReferenceInstruction)?.reference as? FieldReference
        it.opcode == Opcode.IPUT && field != null && field.definingClass == speedometer &&
            field.type == "I" && field.name != limit.name
    }
    val register = (code[store] as TwoRegisterInstruction).registerB
    val units = code.firstNotNullOf { ins ->
        ((ins as? ReferenceInstruction)?.reference as? FieldReference)?.takeIf {
            ins.opcode == Opcode.IGET_OBJECT && it.definingClass == speedometer && it.type == unitType
        }
    }
    val kmh = code.firstNotNullOf { ins ->
        ((ins as? ReferenceInstruction)?.reference as? FieldReference)?.takeIf {
            ins.opcode == Opcode.SGET_OBJECT && it.type == unitType
        }
    }
    val name = "blitzerReadSpeedLimit"
    check(clazz.methods.none { it.name == name })
    val reader = ImmutableMethod(
        owner, name, listOf(ImmutableMethodParameter(speedometer, null, null)), "V",
        AccessFlags.PRIVATE.value or AccessFlags.STATIC.value, null, null, MutableMethodImplementation(4),
    ).toMutable().apply {
        addInstructions(
            0,
            """
                iget v0, p0, $speedometer->${limit.name}:I
                iget-object v1, p0, $speedometer->${units.name}:$unitType
                sget-object v2, ${kmh.definingClass}->${kmh.name}:$unitType
                if-eqz v1, :done
                if-eq v1, v2, :metric
                const/4 v1, 0x1
                goto :send
                :metric
                const/4 v1, 0x0
                :send
                invoke-static { v0, v1 }, $LIMITS->live(IZ)V
                :done
                return-void
            """,
        )
    }
    clazz.methods.add(reader)
    speed.addInstruction(store + 1, "invoke-static/range { v$register .. v$register }, $owner->$name($speedometer)V")
    logger.info("Blitzer.de: Maps speed updates connected")
}
