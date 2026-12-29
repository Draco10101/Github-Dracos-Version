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

enum class NavigationDirection {
    RIGHT,
    LEFT,
    BACK
}

enum class ServerVoiceAction {
    KILL,
    START,
    SYNC_NOW,
    STATUS
}

enum class WorkspaceModeVoiceTarget {
    LIVE_WEB,
    CODE_STUDIO
}

sealed interface CyberLabVoiceCommand {
    data class GenerateMusic(
        val prompt: String,
        val category: String = "SOUNDTRACK"
    ) : CyberLabVoiceCommand

    data class PlaybackControl(val play: Boolean) : CyberLabVoiceCommand

    data class NavigateTab(val tab: CyberLabTab) : CyberLabVoiceCommand

    data class MoveDirection(val direction: NavigationDirection) : CyberLabVoiceCommand

    data class ServerControl(val action: ServerVoiceAction) : CyberLabVoiceCommand

    data class SwitchWorkspaceMode(val target: WorkspaceModeVoiceTarget) : CyberLabVoiceCommand

    data object OpenDiagnosticsLab : CyberLabVoiceCommand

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

        // 1. Server & sync runtime controls (highest priority for instant stop/kill)
        val killServerTriggers = listOf(
            "kill server",
            "stop server",
            "shut down server",
            "shutdown server",
            "terminate server",
            "pause server",
            "disconnect server",
            "disable server",
            "turn off server",
            "kill sync",
            "stop sync",
            "go offline"
        )
        if (killServerTriggers.any { lower.contains(it) }) {
            return CyberLabVoiceCommand.ServerControl(ServerVoiceAction.KILL)
        }
        val startServerTriggers = listOf(
            "start server",
            "resume server",
            "restart server",
            "connect server",
            "enable server",
            "turn on server",
            "bring server online",
            "go online",
            "resume sync"
        )
        if (startServerTriggers.any { lower.contains(it) }) {
            return CyberLabVoiceCommand.ServerControl(ServerVoiceAction.START)
        }
        if (lower.contains("sync server") || lower == "sync now" || lower.contains("force sync")) {
            return CyberLabVoiceCommand.ServerControl(ServerVoiceAction.SYNC_NOW)
        }
        if (lower.contains("server status") || lower.contains("sync status") || lower.contains("check server")) {
            return CyberLabVoiceCommand.ServerControl(ServerVoiceAction.STATUS)
        }

        // 2. Directional navigation ("move right", "move left", "go back")
        val moveRightTriggers = listOf(
            "move right",
            "go right",
            "swipe right",
            "tab right",
            "next tab",
            "next screen",
            "step right",
            "right"
        )
        if (moveRightTriggers.any { lower == it || lower.contains("move right") || lower.contains("go right") || lower.contains("next tab") || lower.contains("next screen") || lower.contains("swipe right") }) {
            return CyberLabVoiceCommand.MoveDirection(NavigationDirection.RIGHT)
        }
        val moveLeftTriggers = listOf(
            "move left",
            "go left",
            "swipe left",
            "tab left",
            "previous tab",
            "prev tab",
            "previous screen",
            "prev screen",
            "step left",
            "left"
        )
        if (moveLeftTriggers.any { lower == it || lower.contains("move left") || lower.contains("go left") || lower.contains("previous tab") || lower.contains("prev tab") || lower.contains("previous screen") || lower.contains("swipe left") }) {
            return CyberLabVoiceCommand.MoveDirection(NavigationDirection.LEFT)
        }
        if (lower == "back" || lower == "go back" || lower == "navigate back") {
            return CyberLabVoiceCommand.MoveDirection(NavigationDirection.BACK)
        }

        // 3. Music generation voice commands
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

        // 4. Music playback control
        if (lower == "stop music" || lower == "stop playback" || lower == "pause music" || lower == "mute music" || lower == "stop audio") {
            return CyberLabVoiceCommand.PlaybackControl(play = false)
        }
        if (lower == "play music" || lower == "resume music" || lower == "start music") {
            return CyberLabVoiceCommand.PlaybackControl(play = true)
        }

        // 5. Research, Bug Hunting & Error Reporting Lab
        val diagnosticsTriggers = listOf(
            "bug lab",
            "bug report",
            "bug hunting",
            "error report",
            "error log",
            "show errors",
            "diagnostics",
            "open diagnostics",
            "open research",
            "research lab",
            "triage"
        )
        if (diagnosticsTriggers.any { lower.contains(it) }) {
            return CyberLabVoiceCommand.OpenDiagnosticsLab
        }

        // 6. Workspace mode switch
        if (lower.contains("code studio") || lower.contains("switch to code") || lower.contains("open editor")) {
            return CyberLabVoiceCommand.SwitchWorkspaceMode(WorkspaceModeVoiceTarget.CODE_STUDIO)
        }
        if (lower.contains("live web") || lower.contains("switch to web") || lower.contains("open web")) {
            return CyberLabVoiceCommand.SwitchWorkspaceMode(WorkspaceModeVoiceTarget.LIVE_WEB)
        }

        // 7. Hands-free sidebar navigation & doc search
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

        // 8. Device sync / PIN shortcut
        if (lower.contains("device sync") || lower.contains("sync device") || lower.contains("sync pin") || lower.contains("open pin")) {
            return CyberLabVoiceCommand.OpenDeviceSync
        }

        // 9. Top-level tab navigation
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
        is CyberLabVoiceCommand.MoveDirection -> when (command.direction) {
            NavigationDirection.RIGHT -> "Moving right to next view"
            NavigationDirection.LEFT -> "Moving left to previous view"
            NavigationDirection.BACK -> "Navigating back"
        }
        is CyberLabVoiceCommand.ServerControl -> when (command.action) {
            ServerVoiceAction.KILL -> "Stopping server connection & background sync"
            ServerVoiceAction.START -> "Starting server connection & resuming sync"
            ServerVoiceAction.SYNC_NOW -> "Triggering immediate cloud sync"
            ServerVoiceAction.STATUS -> "Checking server & diagnostics status"
        }
        is CyberLabVoiceCommand.SwitchWorkspaceMode -> when (command.target) {
            WorkspaceModeVoiceTarget.LIVE_WEB -> "Switching Workspace to Live Web"
            WorkspaceModeVoiceTarget.CODE_STUDIO -> "Switching Workspace to Code Studio"
        }
        is CyberLabVoiceCommand.OpenDiagnosticsLab -> "Opening Bug & Error Lab"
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
