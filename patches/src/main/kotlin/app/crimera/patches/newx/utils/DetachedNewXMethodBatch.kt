package app.crimera.patches.newx.utils

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.util.MethodUtil

/** Resolve and build linked method edits away from every writer-facing view. */
internal class DetachedNewXMethodBatch {
    private class Edit(val owner: MutableClass, val original: MutableMethod, val draft: MutableMethod) {
        fun prepare(): () -> Unit {
            val indexed = owner.methods
            val writer = if (MethodUtil.isDirect(original)) owner.directMethods else owner.virtualMethods
            if (owner.type != original.definingClass || indexed.count { it === original } != 1 ||
                writer.count { it === original } != 1 || draft != original ||
                draft.accessFlags != original.accessFlags || draft.implementation == null
            ) throw PatchException("Detached NewX batch lost a method identity or writer entry")
            return {
                indexed.remove(original)
                writer.remove(original)
                indexed.add(draft)
                writer.add(draft)
            }
        }
    }

    private val edits = mutableListOf<Edit>()

    fun draft(owner: MutableClass, original: MutableMethod, prepared: MutableMethod? = null): MutableMethod {
        val existing = edits.firstOrNull { it.original == original }
        if (existing != null) {
            if (existing.owner !== owner || existing.original !== original || (prepared != null && prepared !== existing.draft)) {
                throw PatchException("Detached NewX batch found a conflicting method identity")
            }
            return existing.draft
        }
        if (prepared === original) throw PatchException("NewX batch cannot stage a live method as a detached edit")
        return (prepared ?: MutableMethod(original)).also { edits.add(Edit(owner, original, it)) }
    }

    fun commit(beforeCommit: () -> Unit = {}) {
        val commits = edits.map(Edit::prepare)
        beforeCommit()
        commits.forEach { it() }
    }
}
