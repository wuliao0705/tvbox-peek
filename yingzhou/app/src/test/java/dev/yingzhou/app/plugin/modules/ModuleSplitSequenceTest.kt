package dev.yingzhou.app.plugin.modules

import org.junit.Assert.*
import org.junit.Test

// P0-5 路D：拆分顺序与每步验收单测。
class ModuleSplitSequenceTest {

    @Test fun orderIsLiveMusicDramaReading() {
        assertEquals(
            listOf(BusinessModuleId.LIVE, BusinessModuleId.MUSIC,
                BusinessModuleId.SHORT_DRAMA, BusinessModuleId.READING),
            ModuleSplitSequence.steps.map { it.module })
        assertTrue(ModuleSplitSequence.validateSequence().isEmpty())
    }

    @Test fun readingIsLastBecauseMigrationHeaviest() {
        val last = ModuleSplitSequence.steps.last()
        assertEquals(BusinessModuleId.READING, last.module)
        assertTrue(last.rationale.contains("数据迁移最重"))
    }

    @Test fun cannotSkipAhead() {
        assertTrue(ModuleSplitSequence.canStart(BusinessModuleId.LIVE, emptySet()))
        assertFalse(ModuleSplitSequence.canStart(BusinessModuleId.MUSIC, emptySet()))
        assertFalse(ModuleSplitSequence.canStart(
            BusinessModuleId.READING,
            setOf(BusinessModuleId.LIVE, BusinessModuleId.MUSIC)))
        assertTrue(ModuleSplitSequence.canStart(
            BusinessModuleId.READING,
            setOf(BusinessModuleId.LIVE, BusinessModuleId.MUSIC,
                BusinessModuleId.SHORT_DRAMA)))
    }

    @Test fun nextModuleFollowsOrder() {
        assertEquals(BusinessModuleId.LIVE,
            ModuleSplitSequence.nextModule(emptySet()))
        assertEquals(BusinessModuleId.SHORT_DRAMA, ModuleSplitSequence.nextModule(
            setOf(BusinessModuleId.LIVE, BusinessModuleId.MUSIC)))
        assertNull(ModuleSplitSequence.nextModule(BusinessModuleId.entries.toSet()))
    }

    @Test fun stepPassesOnlyWithFullEvidence() {
        val step = ModuleSplitSequence.stepOf(BusinessModuleId.LIVE)
        assertTrue(ModuleSplitSequence.stepPassed(step, step.requiredEvidence))
        val missingOne = step.requiredEvidence -
            SplitGateEvidence.DATA_MIGRATION_IDEMPOTENT
        assertFalse(ModuleSplitSequence.stepPassed(step, missingOne))
        assertEquals(listOf(SplitGateEvidence.DATA_MIGRATION_IDEMPOTENT),
            ModuleSplitSequence.missingEvidence(step, missingOne))
    }

    @Test fun everyStepRequiresCoreGates() {
        val core = setOf(
            SplitGateEvidence.EMPTY_HOST_NO_BUSINESS,
            SplitGateEvidence.INSTALL_SHOWS_ZONE,
            SplitGateEvidence.CLOSED_LOOP_USABLE,
            SplitGateEvidence.DISABLE_REMOVES_ALL_ENTRIES,
            SplitGateEvidence.DATA_MIGRATION_IDEMPOTENT,
            SplitGateEvidence.BOTTOM_BAR_UNIFIED,
        )
        ModuleSplitSequence.steps.forEach { step ->
            assertTrue(step.module.name, step.requiredEvidence.containsAll(core))
            assertTrue(step.module.name, step.moduleSpecificChecks.isNotEmpty())
            assertTrue(step.module.name, step.rollback.isNotBlank())
        }
    }

    @Test fun readingStepChecksFourKeysAndCustomColor() {
        val checks = ModuleSplitSequence.stepOf(BusinessModuleId.READING)
            .moduleSpecificChecks.joinToString()
        assertTrue(checks.contains("书架/发现/书源管理/返回主页"))
        assertTrue(checks.contains("自选色"))
    }
}
