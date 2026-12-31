package me.sunsetrqsv.antiseedcracker.packets;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class EnchantmentPacketInterceptorTest {

    @Test
    void mapsEnchantmentMenuTypeIdAcrossMc264JukeboxShift() {
        // MC 26.1-26.3: minecraft:enchantment is protocol menu ID 13.
        assertEquals(13, EnchantmentPacketInterceptor.enchantmentMenuTypeId(ServerVersion.V_26_1));
        assertEquals(13, EnchantmentPacketInterceptor.enchantmentMenuTypeId(ServerVersion.V_26_2));
        assertEquals(13, EnchantmentPacketInterceptor.enchantmentMenuTypeId(ServerVersion.V_26_3));
        assertEquals(13, EnchantmentPacketInterceptor.enchantmentMenuTypeId(null));

        // MC 26.4+ (Protocol 778): minecraft:jukebox inserted at ID 8 shifts minecraft:enchantment to 14.
        assertEquals(14, EnchantmentPacketInterceptor.enchantmentMenuTypeId(ServerVersion.V_26_4));
    }
}
