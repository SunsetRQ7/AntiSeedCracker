package me.sunsetrqsv.antiseedcracker;

import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTList;
import com.github.retrooper.packetevents.protocol.nbt.NBTLong;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.nbt.NBTType;
import me.sunsetrqsv.antiseedcracker.config.PropertiesCoreConfig;
import me.sunsetrqsv.antiseedcracker.packets.AntiEspInterceptor;
import me.sunsetrqsv.antiseedcracker.ui.AscTheme;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class V670DesignAndSecurityTest {

    @Test
    void ascThemeProvidesThreeLayerTokensAndInteractiveComponents() {
        // Primitive -> Semantic -> Hex export consistency
        assertEquals("#5eead4", AscTheme.hex(AscTheme.BRAND));
        assertEquals("#4ade80", AscTheme.hex(AscTheme.PASS));
        assertEquals("#c084fc", AscTheme.hex(AscTheme.UNVERIFIED));

        // Grade color mapping
        assertEquals(AscTheme.PASS, AscTheme.gradeColor("A+"));
        assertEquals(AscTheme.NATIVE, AscTheme.gradeColor("A"));
        assertEquals(AscTheme.WARN, AscTheme.gradeColor("B"));
        assertEquals(AscTheme.FAIL, AscTheme.gradeColor("D"));
        assertEquals(AscTheme.MUTED, AscTheme.gradeColor("UNAUDITED"));

        // Clickable toggle pill flips command
        Component pill = AscTheme.togglePill(true, "/asc toggle antiesp false", "Click to turn off");
        assertNotNull(pill.clickEvent());
        assertEquals(ClickEvent.Action.RUN_COMMAND, pill.clickEvent().action());
        assertEquals("/asc toggle antiesp false", ((ClickEvent.Payload.Text) pill.clickEvent().payload()).value());
        assertTrue(PlainTextComponentSerializer.plainText().serialize(pill).contains("ON"));

        // Pager bar renders page indicator
        Component pager = AscTheme.pagerBar(1, 2, "/asc help");
        String pagerText = PlainTextComponentSerializer.plainText().serialize(pager);
        assertTrue(pagerText.contains("1/2"));
        assertTrue(pagerText.contains("Next"));
    }

    @Test
    void antiEspScrubsNestedShelfDisplayItemNbtForPaper14614() {
        // Simulates MC 26.4.1 minecraft:shelf block entity displaying items with hidden loot/lodestone data
        NBTCompound itemComponents = new NBTCompound();
        itemComponents.setTag("minecraft:lodestone_tracker", new NBTCompound());
        itemComponents.setTag("minecraft:container_loot", new NBTCompound());

        NBTCompound shelfItem = new NBTCompound();
        shelfItem.setTag("id", new NBTString("minecraft:compass"));
        shelfItem.setTag("components", itemComponents);
        shelfItem.setTag("LootTableSeed", new NBTLong(123456789L));

        NBTList<NBTCompound> itemsList = new NBTList<>(NBTType.COMPOUND);
        itemsList.addTag(shelfItem);

        NBTCompound shelfBlockEntity = new NBTCompound();
        shelfBlockEntity.setTag("id", new NBTString("minecraft:shelf"));
        shelfBlockEntity.setTag("Items", itemsList);

        assertTrue(AntiEspInterceptor.scrubBlockEntityNbt(shelfBlockEntity),
                "Shelf block entity with nested sensitive item tags must be scrubbed");
        assertFalse(shelfItem.contains("LootTableSeed"), "Nested LootTableSeed must be removed");
        assertFalse(itemComponents.contains("minecraft:lodestone_tracker"), "Nested lodestone_tracker must be removed");
        assertFalse(itemComponents.contains("minecraft:container_loot"), "Nested container_loot must be removed");
        assertTrue(shelfItem.contains("id"), "Visible item id must remain intact");
    }

    @Test
    void propertiesCoreConfigSupportsToggleReadAndFlip(@TempDir Path tmp) {
        PropertiesCoreConfig cfg = new PropertiesCoreConfig(tmp.resolve("asc.properties"), null);
        assertEquals(Boolean.FALSE, cfg.getToggle("maps"));
        assertEquals(Boolean.TRUE, cfg.getToggle("antiesp"));
        assertNull(cfg.getToggle("nonexistent"));
        assertFalse(PropertiesCoreConfig.toggleKeys().isEmpty());
    }

    @Test
    void protectionVerifierCopyIsPlainAndJargonFree() {
        var lootRes = ProtectionVerifier.probeLootRng(true, true);
        assertFalse(lootRes.summary().contains("Fisher-Yates"),
                "Verifier summary should not expose internal algorithm names to admins");

        var enchRes = ProtectionVerifier.probeEnchantmentRng(true, true, true, true, null);
        assertFalse(enchRes.summary().contains("Netty property-3 SGA"),
                "Verifier summary should use plain wording instead of protocol jargon");
    }
}
