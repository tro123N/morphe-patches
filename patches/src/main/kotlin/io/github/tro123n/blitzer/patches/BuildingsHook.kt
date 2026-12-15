package io.github.tro123n.blitzer.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

/** Resolve the layer by its enum name, and availability and conflicts from Maps' own setter.
 * Initialize the selection once. The normal setter and the UI stay untouched.
 */
internal fun BytecodePatchContext.hookBuildings() {
    val stores = mutableSetOf<String>()
    mapsClassForEach { c ->
        for (m in c.methods) {
            if (m.name != "<init>") continue
            if (m.implementation?.instructions?.any {
                ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "LayersUserPreferencesImpl.init"
            } == true) stores.add(c.type)
        }
    }
    val store = stores.singleOrNull() ?: throw PatchException("layer preferences not unique")
    val owner = mutableClassDefBy(store)
    val init = owner.methods.single { it.name == "<init>" }
    val setter = owner.methods.single { m ->
        m.returnType == "V" && m.params().size == 2 && m.params().last() == "Z" && m.code().any {
            ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "LayersUserPreferencesImpl.setLayer"
        }
    }
    val layer = setter.params().first()
    val enum = mutableClassDefBy(layer).methods.single { it.name == "<clinit>" }.code()
    val at = enum.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "THREE_DIMENSIONAL" }
    if (at < 0) throw PatchException("3D layer not found")
    val field = enum.drop(at + 1).take(6).first { it.opcode == Opcode.SPUT_OBJECT }.fieldRef()!!
    check(field.definingClass == layer && field.type == layer)
    val code = setter.code()
    val readers = code.filter { it.opcode == Opcode.INVOKE_DIRECT }.mapNotNull { it.methodRef() }
        .filter { it.definingClass == store && it.parameterTypes.map { p -> p.toString() } == listOf(layer) }
    val supported = readers.first()
    val conflicts = readers.first { it.returnType == "Ljava/util/Collection;" }
    check(supported.returnType == "Z")
    val selection = code.first { it.opcode == Opcode.IGET_OBJECT && it.fieldRef()?.type == "Ljava/util/EnumSet;" }.fieldRef()!!
    check(selection.definingClass == store)
    val ins = init.code()
    val publish = ins.indexOfLast { it.methodRef()?.toString() == "Ljava/util/EnumSet;->addAll(Ljava/util/Collection;)Z" } + 1
    // The publisher captures a reference in v0 and later casts it to Maps' holder type.
    // No scratch register in this constructor is ours, even after the last addAll.
    check(publish > 0 && ins[publish].opcode == Opcode.IGET_OBJECT &&
        ins[publish].fieldRef()?.type == "Ljava/util/concurrent/Executor;" &&
        ins[publish + 1].opcode == Opcode.NEW_INSTANCE && ins[publish + 7].opcode == Opcode.RETURN_VOID)
    val name = "blitzerSelectBuildings"
    check(owner.methods.none { it.name == name })
    val helper = ImmutableMethod(
        store, name, listOf(ImmutableMethodParameter(store, null, null)), "V",
        AccessFlags.PRIVATE.value or AccessFlags.STATIC.value, null, null, MutableMethodImplementation(5),
    ).toMutable().apply {
        addInstructions(0, """
            sget-object v1, $field
            invoke-direct {p0, v1}, $supported
            move-result v2
            invoke-direct {p0, v1}, $conflicts
            move-result-object v3
            iget-object v0, p0, $selection
            invoke-static {v0, v1, v2, v3}, $BUILDINGS->select(Ljava/util/EnumSet;Ljava/lang/Object;ZLjava/util/Collection;)V
            return-void
        """.trimIndent())
    }
    owner.methods.add(helper)
    init.addInstructionsAtLabel(publish, "invoke-static/range {p0 .. p0}, $store->$name($store)V")
    // Guard the register-preservation invariant on every supported APK.
    val patched = init.code()
    check(patched.size == ins.size + 1 && patched[publish].opcode == Opcode.INVOKE_STATIC_RANGE &&
        patched[publish].methodRef()?.name == name)
}
