/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.twitter.misc.showchangelogs

import app.crimera.patches.twitter.misc.settings.settingsPatch
import app.crimera.patches.twitter.utils.Constants
import app.crimera.patches.twitter.utils.Constants.COMPATIBILITY_X
import app.crimera.patches.twitter.utils.enableSettings
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.addMethod

@Suppress("unused")
val changelogsPatch =
    patch(
        name = "Show changelogs",
        description = "Shows changelogs when new a patch is installed.",
    ) {
        compatibleWith(COMPATIBILITY_X)
        category("Old patches")
        dependsOn(settingsPatch)

        execute {
            mutableClassDefBy("Lcom/twitter/app/main/MainActivity;").apply {
                require(methods.none { it.name == "onCreate" }) {
                    "Main activity already has an onCreate method"
                }

                // Hooking the superclass would show the changelog in unrelated activities.
                addMethod(
                    name = "onCreate",
                    parameters = listOf("Landroid/os/Bundle;"),
                    smali = """
                        invoke-super {p0, p1}, $superclass->onCreate(Landroid/os/Bundle;)V
                        invoke-static {p0}, ${Constants.PATCHES_DESCRIPTOR}/Changelogs;->showChangelog(Landroid/app/Activity;)V
                        return-void
                    """.trimIndent(),
                )
            }

            enableSettings("showChangelogsPatchEnabled")
        }
    }
