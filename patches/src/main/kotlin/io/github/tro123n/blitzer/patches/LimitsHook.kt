package io.github.tro123n.blitzer.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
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
}
