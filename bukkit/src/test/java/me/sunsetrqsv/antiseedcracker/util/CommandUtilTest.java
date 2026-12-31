package me.sunsetrqsv.antiseedcracker.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CommandUtilTest {

    @Test
    void normalizeRootStripsSlashesNamespaceAndCase() {
        assertEquals("seed", CommandUtil.normalizeRoot("/seed"));
        assertEquals("seed", CommandUtil.normalizeRoot("///minecraft:SEED"));
        assertEquals("locate structure stronghold",
                CommandUtil.normalizeRoot("  /minecraft:LOCATE structure stronghold  "));
        assertEquals("", CommandUtil.normalizeRoot(null));
        assertEquals("", CommandUtil.normalizeRoot("   "));
    }

    @Test
    void startsWithWordChecksWordBoundary() {
        assertTrue(CommandUtil.startsWithWord("seed", "seed"));
        assertTrue(CommandUtil.startsWithWord("seed extra", "seed"));
        assertFalse(CommandUtil.startsWithWord("seeding", "seed"));
        assertFalse(CommandUtil.startsWithWord(null, "seed"));
    }

    @Test
    void resolveExecuteTargetUnwrapsSimpleAndNestedChains() {
        assertEquals("seed", CommandUtil.resolveExecuteTarget("execute as @s run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute as @s run minecraft:execute at @s run /minecraft:seed"));
        assertNull(CommandUtil.resolveExecuteTarget("seed"));
        assertNull(CommandUtil.resolveExecuteTarget("execute as @s"));
    }

    @Test
    void resolveExecuteTargetUnwrapsReturnRunChains() {
        assertEquals("seed", CommandUtil.resolveExecuteTarget("return run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget("return run /minecraft:seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute as @s run minecraft:return run seed"));
        assertEquals("locate structure stronghold", CommandUtil.resolveExecuteTarget(
                "return run execute as @s run locate structure stronghold"));
        assertNull(CommandUtil.resolveExecuteTarget("return 1"));
        assertNull(CommandUtil.resolveExecuteTarget("return fail"));
    }

    @Test
    void brigadierGrammarSkipsRunUsedAsArgumentWithoutFalsePositives() {
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute if score @s run matches 0 run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute as run run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute store result score @s run run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute store result score run run run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute store result storage minecraft:run run int 1 run seed"));
        assertEquals("say run seed", CommandUtil.resolveExecuteTarget(
                "execute as @s run say run seed"));
    }

    @Test
    void brigadierGrammarHandlesSpacelessRelativeAndLocalCoordinates() {
        assertEquals("seed", CommandUtil.resolveExecuteTarget("execute positioned ~~~ run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget("execute positioned ~1~2~3 run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget("execute positioned 10 ~20~30 run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget("execute positioned 10~20~30 run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget("execute rotated ~~ run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget("execute facing ^^^ run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget("execute if block ~~~ minecraft:air run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget("execute if loaded ~~~ run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget("execute if blocks ~~~ ~~~ ~~~ all run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget("execute store result block ~~~ run int 1 run seed"));
        assertEquals("say ~~~ run seed", CommandUtil.resolveExecuteTarget("execute as @s run say ~~~ run seed"));
    }

    @Test
    void findTopLevelRunRespectsBracketsAndQuotedStrings() {
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute as @s[name=\"[\"] run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute as @s[name=\"\\\"[\"] run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute as @s[tag=run] run seed"));
        assertEquals("locate structure mansion", CommandUtil.resolveExecuteTarget(
                "execute if entity @s[nbt={CustomName:'{\"text\":\"run\"}'}] run locate structure mansion"));
    }

    @Test
    void resolveExecuteTargetFailsClosedWhenDepthExceeded() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < CommandUtil.MAX_EXECUTE_DEPTH + 2; i++) {
            sb.append("execute as @s run ");
        }
        sb.append("seed");
        assertEquals(CommandUtil.DEPTH_EXCEEDED_SENTINEL,
                CommandUtil.resolveExecuteTarget(sb.toString()));
    }
}
