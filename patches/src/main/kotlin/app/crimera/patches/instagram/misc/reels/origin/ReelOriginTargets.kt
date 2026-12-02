/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * Ported from HushGram (https://github.com/SysAdminDoc/HushGram).
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.crimera.patches.instagram.misc.reels.origin

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val OPENING = "$REEL_ORIGIN->opening(Ljava/lang/Object;)V"
internal const val TAB_RESUMED = "$REEL_ORIGIN->reelsTabResumed(Ljava/lang/Object;)V"
internal const val GRID_RESUMED = "$REEL_ORIGIN->postsGridResumed(Ljava/lang/Object;)V"
internal const val TILE_BOUND = "$REEL_ORIGIN->postsTileBound(Ljava/lang/Object;Ljava/lang/Object;)V"

internal const val FRAGMENT = "Landroidx/fragment/app/Fragment;"
internal const val FRAGMENT_ACTIVITY = "Landroidx/fragment/app/FragmentActivity;"
internal const val BUNDLE = "Landroid/os/Bundle;"
internal const val RECYCLER_VIEW = "Landroidx/recyclerview/widget/RecyclerView;"
internal const val TRANSITION_NAME = "Landroid/view/View;->getTransitionName()Ljava/lang/String;"

internal const val USER_KEY = "ClipsProfileTabFragment.ARGS_PROFILE_USER_ID"
internal const val POSTS_GRID = "Lcom/instagram/profile/fragment/ProfileMediaTabFragment;"
internal const val GRID_KEY = "ProfileMediaTabFragment.profile_tab_identifier"
internal const val POSTS_TILE = "profile_grid_item_"

internal class ReelOriginTargets(
    val openProfile: Method,
    val media: Field,
    val tabResume: Method,
    val photoReels: PhotoReelTargets?,
    val writeTrial: (() -> Unit)?,
)

internal class PhotoReelTargets(val gridResume: Method, val tileBind: TileBind, val writeMediaType: () -> Unit)

internal class TileBind(val method: Method, val item: Int, val media: FieldReference)

private fun refuse(why: String): Nothing = throw PatchException("$REEL_ORIGIN_PATCH: $why")

internal fun BytecodePatchContext.findReelOriginTargets(): ReelOriginTargets {
    val openers = authorProfileOpeners()
    val open = openers.singleOrNull() ?: refuse(
        "expected one method loading both $OPEN_PROFILE_PAGE and $SHORT_DRAMA_PROFILE, found " + named(openers),
    )
    val opener = "${open.definingClass}->${open.name}"
    if (AccessFlags.STATIC.isSet(open.accessFlags)) refuse("$opener is static")
    val destination = open.parameterTypes.singleOrNull()?.toString()?.takeIf { it.startsWith("L") }
        ?: refuse("$opener doesn't take one object")
    if (open.implementation?.instructions?.firstOrNull() == null) refuse("$opener has no body")
    if (0 in open.jumpTargets()) refuse("a jump or exception handler enters $opener at its first instruction")
    if (open.localRegisterCount() < 1) refuse("$opener has no local register for the hook")
    val media = classDefByOrNull(destination)?.fields
        ?.filter { it.type == MEDIA && !AccessFlags.STATIC.isSet(it.accessFlags) }
        ?.singleOrNull() ?: refuse("$destination doesn't hold exactly one $MEDIA")
    if (open.implementation!!.instructions.none { instruction ->
            instruction.opcode == Opcode.IGET_OBJECT &&
                ((instruction as ReferenceInstruction).reference as FieldReference).let {
                    it.definingClass == destination && it.name == media.name && it.type == MEDIA
                }
        }) refuse("$opener doesn't read $destination->${media.name}")
    mediaIdGetter() ?: refuse("$MEDIA has no public id getter answering a String")

    val creates = classesLoadingString(USER_KEY).flatMap { it.methods }.filter {
        it.name == "onCreate" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(BUNDLE) &&
            !AccessFlags.STATIC.isSet(it.accessFlags) && loadsString(it, USER_KEY)
    }
    val create = creates.singleOrNull() ?: refuse("expected one onCreate(Bundle) reading $USER_KEY, found " + named(creates))
    val tab = classDefByOrNull(create.definingClass) ?: refuse("no Reels tab class")
    val resume = tab.methods.singleOrNull {
        it.name == "onResume" && it.returnType == "V" && it.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("the Reels tab ${tab.type} has no instance onResume()V")
    if (resume.implementation?.instructions?.firstOrNull() == null) refuse("the Reels tab's onResume has no body")
    if (0 in resume.jumpTargets()) refuse("a jump or exception handler enters the Reels tab's onResume at its first instruction")
    if (tab.methods.none { method -> method.calls().any { it == TRANSITION_NAME } }) {
        refuse("the Reels tab doesn't look its tiles up by transition name")
    }
    val grids = tab.fields.filter { it.type == RECYCLER_VIEW && !AccessFlags.STATIC.isSet(it.accessFlags) }
    if (grids.size != 1) refuse("the Reels tab has ${grids.size} RecyclerView fields, not one")
    if (!AccessFlags.PUBLIC.isSet(grids.single().accessFlags)) refuse("the Reels tab's grid ${grids.single().name} isn't public")

    val fragment = superclasses(tab).firstOrNull { it.type == FRAGMENT } ?: refuse("the Reels tab isn't a $FRAGMENT")
    for ((name, returns) in listOf("getActivity" to FRAGMENT_ACTIVITY, "getArguments" to BUNDLE, "isResumed" to "Z")) {
        fragment.methods.singleOrNull {
            it.name == name && it.returnType == returns && it.parameterTypes.isEmpty() &&
                AccessFlags.PUBLIC.isSet(it.accessFlags) && !AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: refuse("$FRAGMENT has no public $name()$returns")
    }

    val extension = classDefByOrNull(REEL_ORIGIN)
    for (name in listOf("opening", "reelsTabResumed")) {
        extension?.methods?.singleOrNull {
            it.name == name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;") &&
                AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: refuse("extension has no public static $name(Ljava/lang/Object;)V")
    }
    return ReelOriginTargets(open, media, resume, findPhotoReelTargets(), findTrialBridge())
}

private fun BytecodePatchContext.findTrialBridge(): (() -> Unit)? = try {
    activeTrialBridge(REEL_ORIGIN_PATCH)
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. $REEL_ORIGIN_PATCH goes in looking for trial reels too.")
    null
}

private fun BytecodePatchContext.findPhotoReelTargets(): PhotoReelTargets? = try {
    val grid = classDefByOrNull(POSTS_GRID) ?: refuse("no $POSTS_GRID")
    val resume = grid.methods.singleOrNull {
        it.name == "onResume" && it.returnType == "V" && it.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("the posts grid has no instance onResume()V")
    resume.afterSuperResume()
    val create = grid.methods.singleOrNull { it.name == "onCreate" && it.parameterTypes.map(Any::toString) == listOf(BUNDLE) }
    if (create == null || GRID_KEY !in create.strings()) refuse("the posts grid's onCreate doesn't read $GRID_KEY")
    val grids = grid.fields.filter { it.type == RECYCLER_VIEW && !AccessFlags.STATIC.isSet(it.accessFlags) }
    if (grids.size != 1) refuse("the posts grid has ${grids.size} RecyclerView fields, not one")
    if (!AccessFlags.PUBLIC.isSet(grids.single().accessFlags)) refuse("the posts grid's ${grids.single().name} isn't public")
    if (superclasses(grid).none { it.type == FRAGMENT }) refuse("the posts grid isn't a $FRAGMENT")
    classDefByOrNull(REEL_ORIGIN)?.methods?.singleOrNull {
        it.name == "postsGridResumed" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;") &&
            AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("extension has no public static postsGridResumed(Ljava/lang/Object;)V")
    PhotoReelTargets(resume, findTileBind(), mediaTypeBridge(REEL_ORIGIN_PATCH))
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. $REEL_ORIGIN_PATCH goes in finding video reels alone.")
    null
}

private fun BytecodePatchContext.findTileBind(): TileBind {
    val binders = classesLoadingString(POSTS_TILE).flatMap { it.methods }.filter { loadsString(it, POSTS_TILE) }
    val bind = binders.singleOrNull() ?: refuse(
        "expected one method loading $POSTS_TILE, found " +
            if (binders.isEmpty()) "none" else binders.joinToString { "${it.definingClass}->${it.name}" },
    )
    val binder = "${bind.definingClass}->${bind.name}"
    if (AccessFlags.STATIC.isSet(bind.accessFlags) || bind.returnType != "V") refuse("$binder isn't an instance method returning void")
    val code = bind.implementation?.instructions?.toList() ?: refuse("$binder has no body")
    val parameters = bind.parameterTypes.map(Any::toString)
    val reads = code.filter { it.opcode == Opcode.IGET_OBJECT }
        .map { (it as ReferenceInstruction).reference as FieldReference }
        .filter { it.type == MEDIA && parameters.count(it.definingClass::equals) == 1 }
        .distinctBy { it.toString() }
    val media = reads.singleOrNull()
        ?: refuse("$binder doesn't read one $MEDIA of an item it binds, found ${reads.size}")
    classDefByOrNull(media.definingClass)?.fields?.singleOrNull {
        it.name == media.name && it.type == MEDIA && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("${media.definingClass} doesn't declare ${media.name}")
    if (0 in bind.jumpTargets()) refuse("a jump or exception handler enters $binder at its first instruction")
    if (bind.localRegisterCount() < 2) refuse("$binder has fewer than two local registers for the hook")
    classDefByOrNull(REEL_ORIGIN)?.methods?.singleOrNull {
        it.name == "postsTileBound" && it.returnType == "V" &&
            it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;", "Ljava/lang/Object;") &&
            AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("extension has no public static postsTileBound(Ljava/lang/Object;Ljava/lang/Object;)V")
    val before = parameters.subList(0, parameters.indexOf(media.definingClass))
    return TileBind(bind, 1 + before.sumOf { if (it == "J" || it == "D") 2 else 1 }, media)
}

internal fun Method.afterSuperResume(): Int {
    val code = implementation?.instructions?.toList() ?: refuse("the posts grid's onResume has no body")
    val supers = code.indices.filter { at ->
        val called = (code[at] as? ReferenceInstruction)?.reference as? MethodReference
        code[at].opcode == Opcode.INVOKE_SUPER && called?.name == "onResume" && called.returnType == "V" &&
            called.parameterTypes.isEmpty()
    }
    val index = (supers.singleOrNull() ?: refuse("the posts grid's onResume doesn't call super.onResume once, found ${supers.size}")) + 1
    if (index !in code.indices) refuse("the posts grid's onResume ends on its super call")
    if (index in jumpTargets()) refuse("something in the posts grid's onResume jumps to just past its super call")
    return index
}

private fun named(methods: List<Method>): String =
    if (methods.isEmpty()) "none" else methods.joinToString { "${it.definingClass}->${it.name}" }

private fun BytecodePatchContext.superclasses(tab: ClassDef): List<ClassDef> {
    val found = mutableListOf<ClassDef>()
    var next = tab.superclass
    while (next != null && found.size < 16) {
        val superclass = classDefByOrNull(next) ?: break
        found += superclass
        next = superclass.superclass
    }
    return found
}

private fun Method.strings(): Set<String> = implementation?.instructions
    ?.mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }?.toSet().orEmpty()

private fun Method.calls(): List<String> = implementation?.instructions
    ?.mapNotNull { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.toString() }.orEmpty()
