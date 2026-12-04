package com.example.myassistant.skills

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.NavigationParser

/**
 * Opens turn-by-turn navigation (T-027). Tries the Google Maps navigation URI first, then falls
 * back to a generic geo: search that any maps app can handle.
 */
class NavigationSkill(
    private val resolvePlace: suspend (String) -> String? = { null },
) : Skill {
    override val id = "navigate"

    override fun match(utterance: Utterance): Match? {
        val request = NavigationParser.command(utterance.raw) ?: return null
        return Match(1.0f, mapOf("destination" to request.destination, "app" to request.app))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val requested = match.slots.getValue("destination")
        val label = requested.lowercase().trim()
        // Saved destinations (T-074): "take me home" / "navigate to work" / custom labels.
        val destination = resolvePlace(label) ?: requested
        if (label in setOf("home", "work") && destination == requested) {
            return AssistantResponse(
                "Save your $label address first: say \"save my $label address as …\", then ask again.",
            )
        }
        val encoded = Uri.encode(destination)
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        val app = match.slots["app"].orEmpty()
        val pkg = when {
            app.isBlank() -> null
            app.equals("Maps", true) || app.equals("Google Maps", true) -> "com.google.android.apps.maps"
            else -> {
                val matches = findLaunchableApps(ctx.appContext, app)
                if (matches.size != 1) return AssistantResponse(
                    if (matches.isEmpty()) "I couldn't find $app on this phone." else "More than one app matches $app.",
                )
                matches.single().packageName
            }
        }

        val navigation = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$encoded")).addFlags(flags)
            .setPackage(pkg)
        try {
            ctx.appContext.startActivity(navigation)
            return AssistantResponse("Starting navigation to $destination.")
        } catch (e: ActivityNotFoundException) {
            // Google Maps not installed — fall back to a generic geo search.
        }

        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")).addFlags(flags).setPackage(pkg)
        return try {
            ctx.appContext.startActivity(geo)
            AssistantResponse("Opening maps for $destination.")
        } catch (e: ActivityNotFoundException) {
            AssistantResponse(Spoken.failed("open a maps app"))
        }
    }
}
