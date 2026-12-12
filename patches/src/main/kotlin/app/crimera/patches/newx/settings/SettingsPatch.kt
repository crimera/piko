package app.crimera.patches.newx.settings

import app.crimera.patches.settings.insertSettingsStartupHook
import app.crimera.patches.settings.prepareSettingsRegistryLoad
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.misc.extension.newXInitHook
import app.crimera.patches.newx.utils.Constants.SETTINGS_HOST_DESCRIPTOR
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.literal
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patches.all.misc.resources.addAppResources
import app.morphe.patches.all.misc.resources.addResourcesPatch
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

internal val newXSettingsPatch =
    patch(default = false) {
        dependsOn(
            newXExtensionPatch,
            newXSettingsResourcePatch,
            addResourcesPatch,
        )

        execute {
            addAppResources("shared")
            addAppResources("newx")
            prepareSettingsRegistryLoad()

            val target = resolveSettingsRowModelTarget()
            patchSettingsRowModel(target) { iconType -> pikoSettingsIconGetter(iconType) }

            // sharedExtensionPatch finalizes after this patch and inserts Utils.setContext at
            // index zero, so registry loading always follows shared context initialization. The
            // host (logger, resource prefix, theme, built-ins) must be installed before the load.
            insertSettingsStartupHook(
                method = newXInitHook.fingerprint.method,
                hostInstallDescriptor = SETTINGS_HOST_INSTALL_DESCRIPTOR,
            )
        }
    }

internal fun resolveSettingsIconField(iconType: String): FieldReference =
    resolveNewXIconField(iconType, "ic_vector_settings_stroke", "settings")

internal fun resolveNewXIconField(
    iconType: String,
    drawableName: String,
    label: String,
): FieldReference {
    val drawableId = resourceId(ResourceType.DRAWABLE, drawableName)
    val fingerprint =
        Fingerprint(
            definingClass = "Lcom/x/icons/",
            name = "<clinit>",
            returnType = "V",
            parameters = emptyList(),
            filters = listOf(literal(drawableId)),
        )
    val fields =
        fingerprint.scopedMatchAll().mapNotNull { match ->
            val literalIndex = match.instructionMatches.single().index
            match.method.instructions
                .drop(literalIndex + 1)
                .take(4)
                .firstOrNull {
                    it.opcode == Opcode.SPUT_OBJECT &&
                        it.getReference<FieldReference>()?.type == iconType
                }?.getReference<FieldReference>()
        }.distinctBy(FieldReference::toString)

    return requireExactlyOne("NewX $label icon field ($drawableName)", fields)
}

private const val SETTINGS_HOST_INSTALL_DESCRIPTOR = "$SETTINGS_HOST_DESCRIPTOR->install()V"
