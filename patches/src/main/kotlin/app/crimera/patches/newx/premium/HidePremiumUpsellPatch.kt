package app.crimera.patches.newx.premium

import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.SettingReadRegisterConstraint
import app.crimera.patches.settings.injectRead
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.common.hasComposeShape
import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.morphe.patcher.Fingerprint
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.p0Register

private const val HOME_STATE_SCOPE = "Lcom/x/home/"
private const val HOME_TABBED_SCOPE = "Lcom/x/home/tabbed/"
private const val FUNCTION_PREFIX = "Lkotlin/jvm/functions/Function"
private const val FUNCTION0_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"

/**
 * The home-nav header's nullable state is both the sibling discriminator and the value the hook
 * nulls to skip the upsell chip. Its position is not stable (12.32 inserted a refresh-state
 * parameter before it), so it is resolved by role: the only parameter owned by the home package
 * outside its tabbed UI package. The header takes only `Function0` callbacks, which separates it
 * from the scaffold siblings that also carry the state but take `Function1`/`Function2` callbacks.
 */
private fun homeNavStateParameterIndex(parameters: List<String>): Int? {
    val callbacks = parameters.filter { it.startsWith(FUNCTION_PREFIX) }
    if (callbacks.size < 3 || callbacks.any { it != FUNCTION0_DESCRIPTOR }) return null
    return requireAtMostOne(
        label = "NewX home-nav state parameter",
        candidates =
            parameters.indices.filter { index ->
                parameters[index].startsWith(HOME_STATE_SCOPE) &&
                    !parameters[index].startsWith(HOME_TABBED_SCOPE)
            },
    )
}

private object NewXHomeTabbedScaffoldClassFingerprint : Fingerprint(
    definingClass = HOME_TABBED_SCOPE,
    returnType = "V",
    filters =
        listOf(
            string("scaffold_home_tabbed"),
        ),
)

/**
 * Top bar header composable in Compose home tabbed scaffold.
 *
 * The scaffold and tab bar siblings in the same class also satisfy the generic Compose shape, and
 * the first dex-order match was silently the scaffold. The header's nullable home-nav state
 * parameter is the discriminator, and nulling that parameter is the mutation contract: the
 * header's only branch on it renders the upsell chip.
 */
private object NewXHomeNavUpsellComposableFingerprint : Fingerprint(
    returnType = "V",
    custom = { method, _ ->
        val parameters = method.parameterDescriptors()
        parameters.hasComposeShape(
            required =
                listOf(
                    "Landroidx/compose/ui/Modifier;",
                    "Landroidx/compose/runtime/Composer;",
                ),
            last = "I",
            objectFirst = true,
        ) &&
            homeNavStateParameterIndex(parameters) != null
    },
)

@Suppress("unused")
val hidePremiumUpsellPatch =
    patch(
        name = "NewX: Hide premium upsell",
        description = "Hides the premium upsell chip from the NewX home top bar.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        val hidePremiumUpsell =
            newXToggle(
                id = "newx.content.hide_premium_upsell",
                category = Categories.CONTENT,
                strings = settingStrings("piko_newx_hide_premium_upsell"),
                order = 200,
                defaultValue = true,
                rebootApp = true,
            )

        execute {
            // Multiple scaffold methods share the marker, but only one class owns the header.
            val scaffold =
                requireExactlyOne(
                    label = "NewX home tabbed scaffold class",
                    candidates = NewXHomeTabbedScaffoldClassFingerprint.matchAllClasses(),
                )
            val composeMatch =
                requireExactlyOne(
                    label = "NewX home-nav upsell composable",
                    candidates = NewXHomeNavUpsellComposableFingerprint.matchAll(scaffold),
                )
            composeMatch.method.apply {
                // The fingerprint guarantees this register holds the nullable home-nav state.
                val stateIndex =
                    homeNavStateParameterIndex(parameterDescriptors())
                        ?: throw PatchException("NewX home-nav upsell composable lost its state parameter")
                val stateRegister =
                    p0Register +
                        parameterDescriptors().take(stateIndex).fold(0) { width, descriptor ->
                            width + if (descriptor == "J" || descriptor == "D") 2 else 1
                        }
                val read =
                    hidePremiumUpsell.injectRead(
                        method = this,
                        index = 0,
                        registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
                    )
                insertHook(index = read.nextIndex, relocateBranchTargets = false) {
                    ifEqz(read.register, Target.Original)
                    constInt(stateRegister, 0)
                }
            }
        }
    }
