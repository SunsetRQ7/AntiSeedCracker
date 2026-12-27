package me.sunsetrqsv.antiseedcracker.security;

import me.sunsetrqsv.antiseedcracker.util.CommandUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic seeded Brigadier fuzzer (3,600 generated cases) proving:
 * <ul>
 *   <li>0% false negatives across 1,600 obfuscated {@code /seed}, {@code /locate}, {@code /execute},
 *       and {@code /return run} bypass payloads.</li>
 *   <li>0% false positives across 1,600 normal Survival commands and decoy substrings.</li>
 *   <li>0 crashes, 0 {@link StackOverflowError}s, and zero catastrophic backtracking across 400
 *       structural chaos / ReDoS payloads up to 16 KB.</li>
 * </ul>
 */
class CommandUtilFuzzTest {

    private static final long FUZZ_SEED = 0xA5C6_2026_1227L;

    private static final String[] PROTECTED_TARGETS = {
            "seed",
            "minecraft:seed",
            "locate structure minecraft:village",
            "locate biome minecraft:cherry_grove",
            "locate poi minecraft:home",
            "minecraft:locate structure stronghold",
            "minecraft:locatebiome badlands"
    };

    private static final String[] EXECUTE_CLAUSES = {
            "as @s",
            "as @p",
            "as @e[type=player,limit=1]",
            "at @s",
            "positioned ~ ~ ~",
            "positioned ~~~",
            "positioned ~1~-2~3",
            "positioned ^^^",
            "positioned 10~20~30",
            "positioned as @p",
            "positioned over motion_blocking",
            "rotated ~ ~",
            "rotated ~~",
            "rotated as @s",
            "facing entity @p eyes",
            "facing ~~~",
            "in minecraft:overworld",
            "in minecraft:the_nether",
            "anchored eyes",
            "align xyz",
            "on origin",
            "if score @s run matches 0",
            "unless score @s run = @p run",
            "if entity @a[nbt={CustomName:'{\"text\":\"run seed\"}'}]",
            "if block ~~~ minecraft:stone",
            "store result score @s run",
            "store success storage mc:run path int 1"
    };

    private static final String[] BENIGN_COMMANDS = {
            "msg Steve meet at the seed farm to locate my base",
            "tell Alex need wheat seeds and pumpkin seeds",
            "w Bob let's run to spawn",
            "r ok coming",
            "me put a locate sign near execute_base",
            "say run seed is just chat text",
            "help seed",
            "list",
            "spawn",
            "home return_hall",
            "sethome seed_farm",
            "tpa SeedMaster",
            "tpaccept",
            "warp market",
            "bal",
            "pay ReturnRunner 100",
            "ah search melon_seeds",
            "claim",
            "trust Alex",
            "return 0",
            "return 1",
            "return fail",
            "execute as @s run say run seed",
            "execute positioned ~~~ run msg Alex locate village",
            "execute if score @s seed matches 0 run tell Steve ok"
    };

    private static boolean wouldBlockProtectedCommand(String rawCommand) {
        String norm = CommandUtil.normalizeRoot(rawCommand);
        if (isProtectedTarget(norm)) {
            return true;
        }
        String target = CommandUtil.resolveExecuteTarget(norm);
        if (target == null) {
            return false;
        }
        return CommandUtil.DEPTH_EXCEEDED_SENTINEL.equals(target) || isProtectedTarget(target);
    }

    private static boolean isProtectedTarget(String norm) {
        return CommandUtil.startsWithWord(norm, "seed")
                || CommandUtil.startsWithWord(norm, "locate")
                || CommandUtil.startsWithWord(norm, "locatebiome");
    }

    private static String randomizeCase(SplittableRandom rng, String input) {
        if (rng.nextInt(3) != 0) return input;
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (Character.isLetter(c) && rng.nextBoolean()) {
                sb.append(Character.toUpperCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    @Test
    @Timeout(value = 2, unit = TimeUnit.SECONDS)
    void fuzz1600MaliciousBypassPayloadsAre100PercentBlocked() {
        SplittableRandom rng = new SplittableRandom(FUZZ_SEED);
        final int cases = 1_600;

        for (int i = 0; i < cases; i++) {
            String target = PROTECTED_TARGETS[rng.nextInt(PROTECTED_TARGETS.length)];
            int depth = rng.nextInt(0, 6);
            StringBuilder cmd = new StringBuilder();

            int slashes = rng.nextInt(0, 4);
            for (int s = 0; s < slashes; s++) cmd.append('/');
            if (rng.nextBoolean()) cmd.append("  ");

            for (int d = 0; d < depth; d++) {
                if (rng.nextInt(4) == 0) {
                    cmd.append(rng.nextBoolean() ? "minecraft:return run " : "return run ");
                } else {
                    cmd.append(rng.nextBoolean() ? "minecraft:execute " : "execute ");
                    int clauses = rng.nextInt(1, 5);
                    for (int c = 0; c < clauses; c++) {
                        cmd.append(EXECUTE_CLAUSES[rng.nextInt(EXECUTE_CLAUSES.length)]).append(' ');
                    }
                    cmd.append("run ");
                }
            }
            cmd.append(target);
            String finalCmd = randomizeCase(rng, cmd.toString());

            assertTrue(wouldBlockProtectedCommand(finalCmd),
                    "Fuzz bypass slipped through [seed=" + FUZZ_SEED + ", case=" + i + "]: " + finalCmd);
        }
    }

    @Test
    @Timeout(value = 2, unit = TimeUnit.SECONDS)
    void fuzz1600BenignSurvivalCommandsHaveZeroFalsePositives() {
        SplittableRandom rng = new SplittableRandom(FUZZ_SEED ^ 0x55AA_55AAL);
        final int cases = 1_600;

        for (int i = 0; i < cases; i++) {
            String base = BENIGN_COMMANDS[rng.nextInt(BENIGN_COMMANDS.length)];
            String prefix = rng.nextBoolean() ? "/" : "";
            String suffix = rng.nextInt(4) == 0 ? " " + rng.nextInt(10_000) : "";
            String finalCmd = randomizeCase(rng, prefix + base + suffix);

            assertFalse(wouldBlockProtectedCommand(finalCmd),
                    "Benign Survival command falsely blocked [seed=" + FUZZ_SEED + ", case=" + i + "]: " + finalCmd);
        }
    }

    @Test
    @Timeout(value = 2, unit = TimeUnit.SECONDS)
    void fuzz400ChaosAndRedosPayloadsNeverCrashOrBacktrack() {
        SplittableRandom rng = new SplittableRandom(FUZZ_SEED ^ 0xCAFE_BABEL);

        // 1. Deeply nested chains beyond MAX_EXECUTE_DEPTH (depth 18..64) must fail-closed cleanly.
        for (int i = 0; i < 100; i++) {
            int depth = 18 + rng.nextInt(47);
            StringBuilder sb = new StringBuilder(depth * 24);
            for (int d = 0; d < depth; d++) {
                sb.append(rng.nextBoolean() ? "execute as @s run " : "return run ");
            }
            sb.append("say hi");
            String resolved = CommandUtil.resolveExecuteTarget(CommandUtil.normalizeRoot(sb.toString()));
            assertEquals(CommandUtil.DEPTH_EXCEEDED_SENTINEL, resolved,
                    "Deep chain (depth=" + depth + ") must fail-closed with DEPTH_EXCEEDED_SENTINEL");
        }

        // 2. 300 structural chaos / unclosed bracket / quote / 16KB pathological payloads.
        String alphabet = " /:\\~^\"'[]{}runseedexecute0123456789\t";
        for (int i = 0; i < 300; i++) {
            int len = (i % 20 == 0) ? 16_384 : rng.nextInt(0, 512);
            StringBuilder sb = new StringBuilder(len);
            if (i % 3 == 0) sb.append("/execute ");
            for (int j = 0; j < len; j++) {
                sb.append(alphabet.charAt(rng.nextInt(alphabet.length())));
            }
            String norm = CommandUtil.normalizeRoot(sb.toString());
            CommandUtil.resolveExecuteTarget(norm);
        }
    }
}
