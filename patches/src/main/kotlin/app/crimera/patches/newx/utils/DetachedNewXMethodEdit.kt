package app.crimera.patches.newx.utils

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.util.MethodUtil

/** Keep a failed insertion and all of its branch fixups off the class used by the DEX writer. */
internal fun MutableClass.editDetachedMethod(original: MutableMethod, edit: (MutableMethod) -> Unit) {
    val indexed = methods
    // Morphe keeps these writer-facing views separately. Resolve and verify both before touching either.
    val writerView = if (MethodUtil.isDirect(original)) directMethods else virtualMethods
    if (type != original.definingClass || indexed.count { it === original } != 1 ||
        writerView.count { it === original } != 1
    ) throw PatchException("Detached edit lost the original owner or writer entry")
    val draft = MutableMethod(original)
    edit(draft)
    if (draft != original || MethodUtil.isDirect(draft) != MethodUtil.isDirect(original) ||
        draft.accessFlags != original.accessFlags
    ) throw PatchException("Detached edit changed method identity")
    // Nothing in the committed object has participated in building or validating the hook.
    indexed.remove(original)
    writerView.remove(original)
    indexed.add(draft)
    writerView.add(draft)
}
