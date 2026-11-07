package app.crimera.patches.newx.utils

import app.morphe.patcher.patch.InstallerType
import app.morphe.patcher.patch.PatchAvailability
import app.morphe.patcher.patch.PatchBuilder

internal fun PatchBuilder<*>.unsupportedOnMount(default: Boolean = true) {
    availability { _, _ ->
        if (default) PatchAvailability.ENABLED else PatchAvailability.DISABLED
    }
}

internal fun PatchBuilder<*>.requiresPackageChange(default: Boolean = false) {
    availability { installer, _ ->
        when {
            installer == InstallerType.MOUNT -> PatchAvailability.UNAVAILABLE
            default -> PatchAvailability.ENABLED
            else -> PatchAvailability.DISABLED
        }
    }
}
