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
    void findTopLevelRunRespectsBracketsAndQuotedStrings() {
        // Bracket inside quotes must not desync bracket depth.
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute as @s[name=\"[\"] run seed"));
        // Escaped quote followed by unbalanced bracket inside quotes.
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute as @s[name=\"\\\"[\"] run seed"));
        // 'run' inside selector brackets must be ignored; outer 'run' must match.
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute as @s[tag=run] run seed"));
        // 'run' inside NBT braces must be ignored.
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
