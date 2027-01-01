package app.crimera.patches.newx.misc.videowebsitecard

import app.crimera.patches.newx.settings.AggregateGroup
import app.crimera.patches.newx.settings.AggregateGroupNode
import app.crimera.patches.newx.settings.AggregateSetting
import app.crimera.patches.newx.settings.AggregateSettingNode
import app.crimera.patches.newx.settings.NewXContributionDiscovery
import app.crimera.patches.newx.settings.NewXValidationInputs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NativePlayerForVideoWebsiteCardsSettingsTest {
    @Test
    fun `native player setting references explicit title and summary string resources`() {
        val repositoryRoot = NewXValidationInputs.repositoryRoot()
        val resourceNames = NewXValidationInputs.resourceNames(repositoryRoot)
        val settings =
            NewXContributionDiscovery.discover()
                .flatMap { it.categories }
                .flatMap(::collectSettings)

        val setting =
            settings.firstOrNull {
                it.id == "newx.post_actions_media.native_player_for_video_website_cards"
            }

        assertNotNull(setting, "Expected native player toggle to be registered in NewX settings")
        assertEquals(
            "piko_newx_native_player_for_video_website_cards_title",
            setting.titleResourceName,
        )
        assertEquals(
            "piko_newx_native_player_for_video_website_cards_summary",
            setting.summaryResourceName,
        )
        assertTrue(
            setting.titleResourceName in resourceNames,
            "Missing title string resource: ${setting.titleResourceName}",
        )
        assertTrue(
            setting.summaryResourceName in resourceNames,
            "Missing summary string resource: ${setting.summaryResourceName}",
        )
    }

    private fun collectSettings(group: AggregateGroup): List<AggregateSetting> =
        group.children.flatMap { node ->
            when (node) {
                is AggregateGroupNode -> collectSettings(node.group)
                is AggregateSettingNode -> listOf(node.setting)
            }
        }
}
