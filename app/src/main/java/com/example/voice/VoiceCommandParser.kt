package com.example.voice

import com.example.CyberLabTab
import java.util.Locale

enum class SidebarVoiceAction {
    OPEN_SIDEBAR,
    CLOSE_SIDEBAR,
    SHOW_HISTORY,
    CLOSE_HISTORY,
    REFRESH_DOCS,
    SEARCH_DOCS,
    ASK_QUESTION,
    NEXT_FILE,
    PREVIOUS_FILE
}

sealed interface CyberLabVoiceCommand {
    data class GenerateMusic(
        val prompt: String,
        val category: String = "SOUNDTRACK"
    ) : CyberLabVoiceCommand

    data class PlaybackControl(val play: Boolean) : CyberLabVoiceCommand

    data class NavigateTab(val tab: CyberLabTab) : CyberLabVoiceCommand

    data class SidebarControl(
        val action: SidebarVoiceAction,
        val query: String? = null
    ) : CyberLabVoiceCommand

    data object OpenDeviceSync : CyberLabVoiceCommand

    data class Unknown(val rawTranscript: String) : CyberLabVoiceCommand
}

object VoiceCommandParser {

    fun parse(transcript: String): CyberLabVoiceCommand {
        val raw = transcript.trim()
        if (raw.isBlank()) return CyberLabVoiceCommand.Unknown("")
        val lower = raw.lowercase(Locale.US).replace(Regex("\\s+"), " ").trim()

        // 1. Music generation voice commands
        val musicTriggers = listOf(
            "generate music",
            "compose music",
            "create music",
            "make music",
            "generate a track",
            "generate track",
            "compose a track",
            "compose track",
            "create a track",
            "create track",
            "make a beat",
            "generate beat",
            "make a jingle",
            "generate jingle",
            "make background music",
            "generate soundtrack"
        )
        val matchedMusicTrigger = musicTriggers.firstOrNull { lower.contains(it) }
        if (matchedMusicTrigger != null) {
            val category = when {
                lower.contains("jingle") -> "JINGLE"
                lower.contains("background") || lower.contains("ambient") || lower.contains("lofi") || lower.contains("lo-fi") -> "BACKGROUND"
                else -> "SOUNDTRACK"
            }
            val afterTrigger = lower.substringAfter(matchedMusicTrigger).trim()
                .removePrefix("about ")
                .removePrefix("for ")
                .removePrefix("with ")
                .removePrefix("like ")
                .trim()
            val prompt = if (afterTrigger.isNotBlank()) {
                afterTrigger.replaceFirstChar { it.titlecase(Locale.US) }
            } else {
                when (category) {
                    "JINGLE" -> "Upbeat hands-free CyberLab synth jingle"
                    "BACKGROUND" -> "Ambient lo-fi coding focus soundscape"
                    else -> "Cyberpunk hands-free synthwave track"
                }
            }
            return CyberLabVoiceCommand.GenerateMusic(prompt = prompt, category = category)
        }

        // 2. Music playback control
        if (lower == "stop music" || lower == "stop playback" || lower == "pause music" || lower == "mute music") {
            return CyberLabVoiceCommand.PlaybackControl(play = false)
        }
        if (lower == "play music" || lower == "resume music" || lower == "start music") {
            return CyberLabVoiceCommand.PlaybackControl(play = true)
        }

        // 3. Hands-free sidebar navigation & doc search
        if (lower.contains("close sidebar") || lower.contains("hide sidebar") || lower.contains("close docs") || lower.contains("dismiss sidebar")) {
            return CyberLabVoiceCommand.SidebarControl(SidebarVoiceAction.CLOSE_SIDEBAR)
        }
        if (lower.contains("open sidebar") || lower.contains("show sidebar") || lower.contains("open docs") || lower.contains("show docs") || lower.contains("docs sidebar")) {
            return CyberLabVoiceCommand.SidebarControl(SidebarVoiceAction.OPEN_SIDEBAR)
        }
        if (lower.contains("close history") || lower.contains("hide history") || lower.contains("back to docs")) {
            return CyberLabVoiceCommand.SidebarControl(SidebarVoiceAction.CLOSE_HISTORY)
        }
        if (lower.contains("show history") || lower.contains("open history") || lower.contains("search history") || lower.contains("doc history")) {
            return CyberLabVoiceCommand.SidebarControl(SidebarVoiceAction.SHOW_HISTORY)
        }
        if (lower.contains("refresh docs") || lower.contains("reload docs") || lower.contains("update docs")) {
            return CyberLabVoiceCommand.SidebarControl(SidebarVoiceAction.REFRESH_DOCS)
        }
        if (lower.contains("next file") || lower.contains("sidebar next")) {
            return CyberLabVoiceCommand.SidebarControl(SidebarVoiceAction.NEXT_FILE)
        }
        if (lower.contains("previous file") || lower.contains("prev file") || lower.contains("sidebar previous")) {
            return CyberLabVoiceCommand.SidebarControl(SidebarVoiceAction.PREVIOUS_FILE)
        }

        val searchPrefixes = listOf("search docs for ", "search sidebar for ", "search for ", "search docs ", "find docs ")
        val matchedSearch = searchPrefixes.firstOrNull { lower.startsWith(it) || lower.contains(it) }
        if (matchedSearch != null) {
            val query = raw.substring(lower.indexOf(matchedSearch) + matchedSearch.length).trim()
            if (query.isNotBlank()) {
                return CyberLabVoiceCommand.SidebarControl(SidebarVoiceAction.SEARCH_DOCS, query = query)
            }
        }

        val askPrefixes = listOf("ask docs ", "ask sidebar ", "ask ai ", "ask ")
        val matchedAsk = askPrefixes.firstOrNull { lower.startsWith(it) }
        if (matchedAsk != null) {
            val query = raw.substring(matchedAsk.length).trim()
            if (query.isNotBlank()) {
                return CyberLabVoiceCommand.SidebarControl(SidebarVoiceAction.ASK_QUESTION, query = query)
            }
        }

        // 4. Device sync / PIN shortcut
        if (lower.contains("device sync") || lower.contains("sync device") || lower.contains("sync pin") || lower.contains("open pin")) {
            return CyberLabVoiceCommand.OpenDeviceSync
        }

        // 5. Top-level tab / sidebar navigation
        return when {
            lower.contains("music") || lower.contains("studio") ->
                CyberLabVoiceCommand.NavigateTab(CyberLabTab.MUSIC)
            lower.contains("analytics") || lower.contains("activity") || lower.contains("logs") ->
                CyberLabVoiceCommand.NavigateTab(CyberLabTab.ANALYTICS)
            lower.contains("profile") || lower.contains("account") || lower.contains("settings") ->
                CyberLabVoiceCommand.NavigateTab(CyberLabTab.PROFILE)
            lower.contains("workspace") || lower.contains("home") || lower.contains("portal") ->
                CyberLabVoiceCommand.NavigateTab(CyberLabTab.WORKSPACE)
            else -> CyberLabVoiceCommand.Unknown(raw)
        }
    }

    fun describe(command: CyberLabVoiceCommand): String = when (command) {
        is CyberLabVoiceCommand.GenerateMusic -> "Composing ${command.category.lowercase()}: \"${command.prompt}\""
        is CyberLabVoiceCommand.PlaybackControl -> if (command.play) "Resuming music playback" else "Stopping music playback"
        is CyberLabVoiceCommand.NavigateTab -> "Navigating to ${command.tab.name.lowercase().replaceFirstChar { it.titlecase() }}"
        is CyberLabVoiceCommand.SidebarControl -> when (command.action) {
            SidebarVoiceAction.OPEN_SIDEBAR -> "Opening sidebar"
            SidebarVoiceAction.CLOSE_SIDEBAR -> "Closing sidebar"
            SidebarVoiceAction.SHOW_HISTORY -> "Showing sidebar history"
            SidebarVoiceAction.CLOSE_HISTORY -> "Returning to contextual docs"
            SidebarVoiceAction.REFRESH_DOCS -> "Refreshing sidebar docs"
            SidebarVoiceAction.SEARCH_DOCS -> "Searching sidebar for \"${command.query}\""
            SidebarVoiceAction.ASK_QUESTION -> "Asking sidebar AI: \"${command.query}\""
            SidebarVoiceAction.NEXT_FILE -> "Selecting next workspace item"
            SidebarVoiceAction.PREVIOUS_FILE -> "Selecting previous workspace item"
        }
        is CyberLabVoiceCommand.OpenDeviceSync -> "Opening Device Sync & PIN Hub"
        is CyberLabVoiceCommand.Unknown -> "Unrecognized command: \"${command.rawTranscript}\""
    }
}
