package app.crimera.patches.newx.timeline

import app.crimera.bytecode.Target
import app.crimera.bytecode.fieldReference
import app.crimera.bytecode.insertHook
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.injectRead
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.checkCast
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

private const val UNIT = "Lkotlin/Unit;"

private object BottomTabReselectedEventFingerprint : Fingerprint(
    definingClass = "Lcom/x/main/api/",
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    filters = listOf(string("BottomTabReselectedEvent(tabType=")),
)

/** Home's collector of reselection events: `if (event.tabType == HOME) forward the event`. */
private fun homeReselectionCollector(event: String) = Fingerprint(
    definingClass = "Lcom/x/home/tabbed/",
    name = "emit",
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;", "Lkotlin/coroutines/Continuation;"),
    filters = listOf(
        checkCast(event),
        methodCall(definingClass = event, parameters = emptyList(), location = MatchAfterImmediately()),
        opcode(Opcode.MOVE_RESULT_OBJECT, location = MatchAfterImmediately()),
        fieldAccess(opcode = Opcode.SGET_OBJECT, name = "HOME", location = MatchAfterImmediately()),
        opcode(Opcode.IF_NE, location = MatchAfterImmediately()),
    ),
)

@Suppress("unused")
val disableHomeBottomTabRetapPatch = patch(
    name = "NewX: Keep your place on Home",
    description = "Tapping the selected Home tab no longer scrolls to the top. The top X logo still works.",
    default = false,
) {
    unsupportedOnMount(default = false)
    compatibleWith(COMPATIBILITY_NEW_X)
    category("NewX patches")

    val keepPlace = newXToggle(
        id = "newx.navigation.disable_bottom_home_retap",
        category = Categories.NAVIGATION,
        strings = settingStrings(
            "piko_newx_disable_bottom_home_retap_title",
            summary = "piko_newx_disable_bottom_home_retap_summary",
        ),
        order = 10,
        defaultValue = true,
    )

    execute {
        val event = requireExactlyOne(
            "NewX bottom tab reselection event",
            BottomTabReselectedEventFingerprint.scopedMatchAll(),
        ).originalClassDef.type
        val collector = requireExactlyOne(
            "NewX Home reselection collector",
            homeReselectionCollector(event).scopedMatchAll(),
        )
        val unit = requireExactlyOne(
            "Kotlin Unit instance",
            classDefBy(UNIT).fields.filter { it.type == UNIT && AccessFlags.STATIC.isSet(it.accessFlags) },
        )

        // The first instruction of the Home branch. Returning here drops only Home's reselection.
        val index = collector.instructionMatches.last().index + 1
        val read = keepPlace.injectRead(method = collector.method, index = index)
        collector.method.insertHook(index = read.nextIndex, relocateBranchTargets = false) {
            ifEqz(read.register, Target.Original)
            sget(read.register, fieldReference("$UNIT->${unit.name}:$UNIT"))
            returnObject(read.register)
        }
    }
}
