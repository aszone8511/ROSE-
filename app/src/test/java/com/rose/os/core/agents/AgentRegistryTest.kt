package com.rose.os.core.agents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentRegistryTest {

    @Test
    fun ecosystemContainsExactCoreAgentsDepartmentsAnd100SubAgents() {
        val registry = RoseEcosystemRegistry()

        assertEquals(CoreAgentId.ROSE, registry.rootAgent.id)
        assertEquals(3, registry.coreAgents.size)
        assertEquals(
            setOf(CoreAgentId.FRIDAY, CoreAgentId.JARVIS, CoreAgentId.ULTRON),
            registry.coreAgents.map { it.id }.toSet()
        )
        assertEquals(10, registry.departments.size)
        assertEquals(100, registry.subAgents.size)
        assertEquals(100, registry.subAgents.map { it.id }.toSet().size)
    }

    @Test
    fun departmentHeadcountsMatchSpecificationExactly() {
        val registry = RoseEcosystemRegistry()
        val expectedCounts = mapOf(
            "engineering" to 16,
            "automation" to 12,
            "research" to 12,
            "content" to 10,
            "design" to 10,
            "marketing" to 10,
            "commercial" to 10,
            "rnd" to 8,
            "finance_legal" to 6,
            "memory_admin" to 6
        )

        for ((deptId, count) in expectedCounts) {
            val actual = registry.subAgentsForDepartment(deptId).size
            assertEquals("Department $deptId count mismatch", count, actual)
        }
    }

    @Test
    fun agentStateUpdatesReflectRealRuntimeActivityAndEmitEvents() {
        val eventBus = AgentEventBus(maxHistory = 50)
        val registry = RoseEcosystemRegistry(eventBus)
        val target = registry.subAgentsForDepartment("engineering").first()

        registry.updateAgentState(
            agentId = target.id,
            state = AgentRuntimeState.EXECUTING,
            taskLabel = "Inspecting GitHub repository"
        )

        val updated = registry.agentState(target.id)
        assertNotNull(updated)
        assertEquals(AgentRuntimeState.EXECUTING, updated.state)
        assertEquals("Inspecting GitHub repository", updated.currentTask)
        assertTrue(eventBus.recentEvents().isNotEmpty())
        assertEquals(target.id, eventBus.recentEvents().last().toNodeId)
    }

    @Test
    fun activeDepartmentSelectionMatchesTaskKeywordsAndTools() {
        val registry = RoseEcosystemRegistry()
        assertEquals("engineering", registry.suggestDepartmentForPrompt("debug my Termux script and edit Kotlin code").id)
        assertEquals("research", registry.suggestDepartmentForPrompt("find best open source MCP servers on GitHub").id)
        assertEquals("automation", registry.suggestDepartmentForPrompt("tap the send button and automate WhatsApp").id)
        assertEquals("finance_legal", registry.suggestDepartmentForPrompt("track my monthly expenses and draft an invoice").id)
        assertEquals("memory_admin", registry.suggestDepartmentForPrompt("remember my morning routine and check calendar").id)
    }
}
