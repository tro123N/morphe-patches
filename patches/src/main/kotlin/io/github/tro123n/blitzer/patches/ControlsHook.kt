package io.github.tro123n.blitzer.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

/**
 * MainLayout publishes rectangles for the controls hosted inside GmmComposeView. These include the
 * compass, even though its "reduce the map viewport" flag is false. Use the unfiltered publisher,
 * not the viewport calculation. Derive the entire chain from the APK rather than pinning R8 names.
 * No instructions of the original layout or gesture handlers are replaced.
 */
internal fun BytecodePatchContext.hookControls() {
    val main = "Lcom/google/android/apps/gmm/base/layout/MainLayout;"
    val layout = mutableClassDefBy(main)
    val list = "Ljava/util/List;"
    val rect = "Landroid/graphics/Rect;"
    val candidates = layout.methods.filter {
        !isStatic(it.accessFlags) && it.params().isEmpty() && it.returnType == "V"
    }.mapNotNull { m ->
        val code = m.code()
        val at = code.indices.singleOrNull { i ->
            i >= 3 && i + 2 < code.size && code[i].opcode == Opcode.INVOKE_STATIC &&
                code[i].methodRef()?.returnType == rect && code[i - 1].opcode == Opcode.CHECK_CAST &&
                code[i - 2].opcode == Opcode.IGET_OBJECT && code[i - 3].opcode == Opcode.CHECK_CAST &&
                code[i + 2].methodRef()?.toString() == "Ljava/util/Collection;->add(Ljava/lang/Object;)Z"
        } ?: return@mapNotNull null
        code to at
    }
    val (code, at) = candidates.singleOrNull() ?: throw PatchException("Maps control rectangles not unique")
    fun cast(i: Int) = ((code[i] as ReferenceInstruction).reference as TypeReference).type
    val entries = (0 until at).last { code[it].methodRef()?.returnType == list }
    val getList = code[entries].methodRef()!!
    val model = code[entries - 2].methodRef()!!
    val state = code[entries - 4].fieldRef()!!
    val getOwner = (entries - 5 downTo 0).mapNotNull { code[it].methodRef() }.first {
        it.definingClass == main && it.returnType == state.definingClass && it.parameterTypes.isEmpty()
    }
    val pair = cast(at - 3)
    val bounds = code[at - 2].fieldRef()!!
    val box = cast(at - 1)
    val convert = code[at].methodRef()!!
    check(code[entries].opcode == Opcode.INVOKE_VIRTUAL && code[entries - 2].opcode == Opcode.INVOKE_VIRTUAL &&
        code[entries - 3].opcode == Opcode.CHECK_CAST && code[entries - 4].opcode == Opcode.IGET_OBJECT &&
        cast(entries - 3) == model.definingClass && model.returnType == getList.definingClass &&
        getList.parameterTypes.isEmpty() && model.parameterTypes.isEmpty() &&
        layout.methods.any { it.toString() == getOwner.toString() && AccessFlags.PRIVATE.isSet(it.accessFlags) } &&
        bounds.definingClass == pair && convert.parameterTypes.map { it.toString() } == listOf(box))
    val name = "blitzerControlBounds"
    check(layout.methods.none { it.name == name })
    val helper = ImmutableMethod(main, name, emptyList(), list,
        AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, MutableMethodImplementation(4)
    ).toMutable().apply {
        addInstructions(0, """
            new-instance v0, Ljava/util/ArrayList;
            invoke-direct {v0}, Ljava/util/ArrayList;-><init>()V
            invoke-direct {p0}, $getOwner
            move-result-object v1
            if-eqz v1, :done
            iget-object v1, v1, $state
            check-cast v1, ${model.definingClass}
            if-eqz v1, :done
            invoke-virtual {v1}, $model
            move-result-object v1
            if-eqz v1, :done
            invoke-virtual {v1}, $getList
            move-result-object v1
            invoke-interface {v1}, Ljava/util/List;->iterator()Ljava/util/Iterator;
            move-result-object v1
            :next
            invoke-interface {v1}, Ljava/util/Iterator;->hasNext()Z
            move-result v2
            if-eqz v2, :done
            invoke-interface {v1}, Ljava/util/Iterator;->next()Ljava/lang/Object;
            move-result-object v2
            check-cast v2, $pair
            iget-object v2, v2, $bounds
            check-cast v2, $box
            if-eqz v2, :next
            invoke-static {v2}, $convert
            move-result-object v2
            invoke-virtual {v0, v2}, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z
            goto :next
            :done
            return-object v0
        """.trimIndent())
    }
    layout.methods.add(helper)
    replaceStub(CONTROLS, "bounds", listOf("Landroid/view/View;"), "Ljava/util/List;", 2, """
        check-cast p0, $main
        invoke-virtual {p0}, $main->$name()Ljava/util/List;
        move-result-object v0
        return-object v0
    """.trimIndent())
}
