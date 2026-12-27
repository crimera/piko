package app.crimera.patches.newx.timeline

import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.models.fieldForToStringLabel
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.returnVoidIfEnabled
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"
private const val IS_HIDDEN_FOR_ZOOM_TO_STRING_LABEL = "ComposerFabState(isHiddenForZoom="

private val composerFabStateToStringFingerprint =
    Fingerprint(
        name = "toString",
        returnType = "Ljava/lang/String;",
        parameters = emptyList(),
        filters = listOf(string(IS_HIDDEN_FOR_ZOOM_TO_STRING_LABEL)),
    )

@Suppress("unused")
val newXHideNewPostButtonPatch =
    patch(
        name = "NewX: Hide compose button",
        description = "Hides the floating compose button on NewX timelines.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        val hideNewPostButton =
            newXToggle(
                id = "newx.timeline.hide_new_post_button",
                category = Categories.TIMELINE,
                strings = settingStrings("piko_newx_hide_new_post_button_title", summary = "piko_newx_hide_new_post_button_summary"),
                order = 300,
                defaultValue = false,
            )

        execute {
            val stateMatch =
                requireExactlyOne(
                    "NewX ComposerFabState.toString",
                    composerFabStateToStringFingerprint.matchAllOrNull().orEmpty(),
                ) { "${it.classDef.type}->${it.method.name}" }
            val isHiddenForZoomField = stateMatch.fieldForToStringLabel(IS_HIDDEN_FOR_ZOOM_TO_STRING_LABEL)
            if (isHiddenForZoomField.type != "Z") {
                throw PatchException(
                    "Expected boolean field for '$IS_HIDDEN_FOR_ZOOM_TO_STRING_LABEL', got $isHiddenForZoomField",
                )
            }

            // R8 repackages the stateless Compose renderer outside com.x.composer.fab, so anchor on the
            // boolean zoom-hide field read inside an external static Composable method.
            val fabRendererFingerprint =
                Fingerprint(
                    returnType = "V",
                    filters =
                        listOf(
                            fieldAccess(
                                opcode = Opcode.IGET_BOOLEAN,
                                definingClass = isHiddenForZoomField.definingClass,
                                name = isHiddenForZoomField.name,
                                type = isHiddenForZoomField.type,
                            ),
                        ),
                )
            val candidates =
                fabRendererFingerprint.matchAllOrNull().orEmpty().filter { candidate ->
                    (candidate.method.accessFlags and AccessFlags.STATIC.value) != 0 &&
                        candidate.classDef.type != stateMatch.classDef.type &&
                        candidate.method.parameterTypes.any { it.toString() == COMPOSER_DESCRIPTOR }
                }
            val fabRenderer =
                requireExactlyOne("NewX composer FAB renderer", candidates) {
                    "${it.classDef.type}->${it.method.name}(${it.method.parameterTypes.joinToString("")})"
                }

            hideNewPostButton.returnVoidIfEnabled(fabRenderer.method, 0)
        }
    }
