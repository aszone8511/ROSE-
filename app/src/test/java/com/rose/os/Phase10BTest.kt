package com.rose.os

import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.SensitiveActionGuard
import com.rose.os.core.security.UserProfile
import com.rose.os.core.skills.InMemorySkillRepository
import com.rose.os.core.skills.RecordedEpisodeTrace
import com.rose.os.core.skills.ReplayStatus
import com.rose.os.core.skills.SkillCompiler
import com.rose.os.core.skills.SkillReplayEngine
import com.rose.os.core.skills.SkillScreenDriver
import com.rose.os.core.world.InMemoryUiWorldGraphRepository
import com.rose.os.core.world.StructuralFingerprinter
import com.rose.os.core.world.UiNodeSnapshotElement
import com.rose.os.core.world.UiScreenState
import com.rose.os.core.world.UiTraceStep
import com.rose.os.core.world.UiWorldGraph
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase10BTest {

    private fun screen(pkg: String, title: String, buttonText: String, resId: String = "btn_search"): UiScreenState =
        UiScreenState(
            packageName = pkg,
            activityHint = "Main",
            elements = listOf(
                UiNodeSnapshotElement(title, "", "header", "android.widget.TextView", false, false, 0, 50, 1080, 140),
                UiNodeSnapshotElement(buttonText, "", resId, "android.widget.ImageButton", true, false, 800, 50, 1050, 140),
                UiNodeSnapshotElement("", "", "search_input", "android.widget.EditText", true, true, 50, 180, 1030, 300)
            )
        )

    @Test
    fun structuralFingerprinter_stableAcrossDynamicTextShifts() {
        val s1 = screen("com.google.android.youtube", "12:01", "Search")
        val s2 = screen("com.google.android.youtube", "12:09", "Search")
        val fp1 = StructuralFingerprinter.fingerprint(s1)
        val fp2 = StructuralFingerprinter.fingerprint(s2)
        assertEquals(fp1.nodeHash, fp2.nodeHash)
        // Passive strip mode drops text labels completely and keeps only viewIds
        val stripped = StructuralFingerprinter.fingerprint(s1, stripLeafText = true)
        assertTrue(stripped.anchorLabels.none { it.equals("Search", ignoreCase = true) })
        assertTrue(stripped.anchorLabels.contains("btn_search"))
    }

    @Test
    fun sensitiveActionGuard_blocksDestructiveSensitiveAmbiguousAndDrift() {
        assertFalse(SensitiveActionGuard.evaluateAction("com.phonepe.app", "CLICK", "Home").allowed)
        assertFalse(SensitiveActionGuard.evaluateAction("com.example.shop", "CLICK", "Place Order").allowed)
        assertFalse(SensitiveActionGuard.evaluateAction("com.example.shop", "CLICK", "Pay Now").allowed)
        assertFalse(SensitiveActionGuard.evaluateAction("com.example.shop", "CLICK", "Delete chat").allowed)
        assertFalse(SensitiveActionGuard.evaluateAction("com.example.shop", "CLICK", "Verify code").allowed)
        assertFalse(SensitiveActionGuard.evaluateAction("com.example.shop", "CLICK", "").allowed)
        assertFalse(SensitiveActionGuard.evaluateAction("com.example.shop", "CLICK", "Open", elementCount = 2).allowed)
        assertFalse(
            SensitiveActionGuard.evaluateAction(
                packageName = "com.other.app",
                actionKind = "CLICK",
                targetLabel = "Search",
                expectedPackage = "com.google.android.youtube"
            ).allowed
        )
        // Non-destructive word containing substring "pin" must NOT false-positive
        assertTrue(SensitiveActionGuard.evaluateAction("com.example.app", "CLICK", "Spinner").allowed)
        assertTrue(SensitiveActionGuard.evaluateAction("com.example.app", "CLICK", "Pinch zoom").allowed)
    }

    @Test
    fun uiWorldGraph_dijkstraAvoidsSensitiveAndUnreliableEdges_andDualWritesAppMaps() {
        val repo = InMemoryUiWorldGraphRepository()
        val projected = mutableListOf<Pair<String, List<String>>>()
        val graph = UiWorldGraph(repo, appMapProjector = { p, l -> projected.add(p to l) })

        val home = screen("com.example.notes", "Notes", "Menu", "menu_btn")
        val menu = screen("com.example.notes", "Menu", "Settings", "settings_btn").copy(
            elements = listOf(UiNodeSnapshotElement("Settings", "", "settings_btn", "android.widget.Button", true, false, 0, 400, 500, 520))
        )
        val settings = screen("com.example.notes", "Settings", "Theme", "theme_btn").copy(
            elements = listOf(UiNodeSnapshotElement("Theme", "", "theme_btn", "android.widget.Button", true, false, 0, 800, 500, 920))
        )
        val hHash = StructuralFingerprinter.fingerprint(home).nodeHash
        val sHash = StructuralFingerprinter.fingerprint(settings).nodeHash

        // Direct sensitive edge (must be skipped!)
        graph.recordTransition(UiTraceStep(home, "CLICK", "Delete all", "", settings, true, 50))
        // Unreliable shortcut (fails 4 times)
        repeat(4) {
            graph.recordTransition(UiTraceStep(home, "CLICK", "QuickJump", "", settings, false, 50))
        }
        // Reliable 2-hop path
        repeat(3) {
            graph.recordTransition(UiTraceStep(home, "CLICK", "Menu", "", menu, true, 120))
            graph.recordTransition(UiTraceStep(menu, "CLICK", "Settings", "", settings, true, 140))
        }

        val path = graph.findShortestReliablePath("com.example.notes", hHash, sHash, minReliability = 0.65)
        assertEquals(2, path.size)
        assertEquals("Menu", path[0].targetSelector)
        assertEquals("Settings", path[1].targetSelector)
        assertTrue(projected.isNotEmpty())
        assertEquals("com.example.notes", projected.first().first)
    }

    @Test
    fun skillCompiler_extractsDeterministicSlotFromTwoVerifiedTraces_andSkipsGuests() {
        val compiler = SkillCompiler()
        val home = screen("com.google.android.youtube", "YouTube", "Search")
        val searchScreen = screen("com.google.android.youtube", "Search", "Back", "btn_back").copy(
            elements = listOf(UiNodeSnapshotElement("", "", "search_box", "android.widget.EditText", true, true, 0, 100, 1000, 200))
        )
        val results = screen("com.google.android.youtube", "Results", "Filter", "btn_filter").copy(
            elements = listOf(UiNodeSnapshotElement("Filter", "", "btn_filter", "android.widget.Button", true, false, 0, 900, 400, 980))
        )

        val t1 = RecordedEpisodeTrace(
            episodeId = "ep1",
            packageName = "com.google.android.youtube",
            goalText = "search youtube for lofi beats",
            steps = listOf(
                UiTraceStep(home, "CLICK", "Search", "", searchScreen, true, 400),
                UiTraceStep(searchScreen, "TYPE_TEXT", "focused_input", "lofi beats", results, true, 500)
            ),
            verifiedSuccess = true,
            isGuest = false
        )
        val t2 = RecordedEpisodeTrace(
            episodeId = "ep2",
            packageName = "com.google.android.youtube",
            goalText = "search youtube for kotlin compose",
            steps = listOf(
                UiTraceStep(home, "CLICK", "Search", "", searchScreen, true, 350),
                UiTraceStep(searchScreen, "TYPE_TEXT", "focused_input", "kotlin compose", results, true, 480)
            ),
            verifiedSuccess = true,
            isGuest = false
        )

        // Guest trace must be rejected
        assertNull(compiler.compileFromTraces(listOf(t1, t2.copy(isGuest = true))))

        val compiled = compiler.compileFromTraces(listOf(t1, t2))
        assertNotNull(compiled)
        assertEquals("search youtube for {query}", compiled!!.intentPattern)
        assertEquals("{query}", compiled.steps[1].argTemplate)
        val match = compiled.matchIntent("search youtube for android studio")
        assertNotNull(match)
        assertEquals("android studio", match!!.slotBindings["query"])
    }

    @Test
    fun skillReplayEngine_enforcesGuestPermissionSensitiveAndDriftFallback() = runBlocking {
        val repo = InMemorySkillRepository()
        val graph = UiWorldGraph(InMemoryUiWorldGraphRepository())
        val home = screen("com.google.android.youtube", "YouTube", "Search")
        val searchScreen = screen("com.google.android.youtube", "Search", "Back", "btn_back").copy(
            elements = listOf(UiNodeSnapshotElement("", "", "search_box", "android.widget.EditText", true, true, 0, 100, 1000, 200))
        )
        val compiler = SkillCompiler()
        val skill = compiler.compileFromTraces(
            listOf(
                RecordedEpisodeTrace("e1", "com.google.android.youtube", "search youtube for cats", listOf(UiTraceStep(home, "CLICK", "Search", "", searchScreen, true, 300)), true),
                RecordedEpisodeTrace("e2", "com.google.android.youtube", "search youtube for dogs", listOf(UiTraceStep(home, "CLICK", "Search", "", searchScreen, true, 300)), true)
            )
        )!!
        repo.upsertSkill(skill)

        var currentScreen = home
        val fakeDriver = object : SkillScreenDriver {
            override fun isConnected() = true
            override fun foregroundPackage() = currentScreen.packageName
            override fun captureState() = currentScreen
            override fun launchApp(packageName: String) = true
            override fun countMatches(selector: String) = 1
            override fun click(selector: String): Boolean {
                currentScreen = searchScreen
                return true
            }
            override fun typeText(text: String) = true
            override fun scroll(forward: Boolean) = true
            override fun swipe(direction: String) = true
            override fun pressBack() = true
            override suspend fun delayMs(ms: Long) {}
        }
        val engine = SkillReplayEngine(fakeDriver, repo, graph)
        val owner = UserProfile("owner", "Raza", AccessLevel.OWNER)
        val guest = UserProfile("g1", "Guest", AccessLevel.LIMITED_GUEST, setOf(RoseCapability.CHAT))

        // 1. Guest locked blocked
        val guestLockOut = engine.replay(skill, mapOf("query" to "birds"), owner, isGuestLocked = true)
        assertEquals(ReplayStatus.ABORTED_GUEST, guestLockOut.status)

        // 2. Guest without SCREEN_CONTROL blocked
        val guestPermOut = engine.replay(skill, mapOf("query" to "birds"), guest, isGuestLocked = false)
        assertEquals(ReplayStatus.ABORTED_PERMISSION, guestPermOut.status)

        // 3. Owner succeeds cleanly with 0 LLM tokens
        val okOut = engine.replay(skill, mapOf("query" to "birds"), owner, isGuestLocked = false)
        assertEquals(ReplayStatus.SUCCEEDED, okOut.status)
        assertFalse(okOut.fallbackToSystem2)

        // 4. Layout drift falls back to System-2
        currentScreen = screen("com.google.android.youtube", "CompletelyDifferent", "Other", "other_id")
        val driftOut = engine.replay(skill, mapOf("query" to "birds"), owner, isGuestLocked = false)
        assertEquals(ReplayStatus.ABORTED_DRIFT, driftOut.status)
        assertTrue(driftOut.fallbackToSystem2)

        // 5. Sensitive step requires biometric approval
        val sensSkill = skill.copy(steps = listOf(skill.steps.first().copy(isSensitive = true, targetSelector = "Confirm")))
        val sensOut = engine.replay(sensSkill, emptyMap(), owner, isGuestLocked = false, biometricApproved = false)
        assertEquals(ReplayStatus.ABORTED_SENSITIVE, sensOut.status)
        assertTrue(sensOut.requiresBiometric)
    }
}
