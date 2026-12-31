package me.sunsetrqsv.antiseedcracker.packets;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.event.UserDisconnectEvent;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.attribute.Attribute;
import com.github.retrooper.packetevents.protocol.component.ComponentTypes;
import com.github.retrooper.packetevents.protocol.component.PatchableComponentMap;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.Equipment;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.world.chunk.Column;
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerJoinGame;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateAttributes;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateAttributes.Property;
import me.sunsetrqsv.antiseedcracker.common.AntiSeedCrackerRuntime;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Netty-level Anti-ESP listener (Folia/Fabric/Sponge-safe, preserves vanilla visuals and death state).
 *
 * <p>Covers {@code ENTITY_EQUIPMENT}, {@code ENTITY_METADATA} (version-aware {@code Player.ADDITIONAL_HEARTS}
 * index: {@code 15} on MC 1.21.0-1.21.8, {@code 17} on MC 1.21.9+ due to the {@code Avatar} superclass),
 * {@code BLOCK_ENTITY_DATA}, {@code CHUNK_DATA} (inline tile-entity {@code LootTableSeed} scrubbing),
 * {@code UPDATE_ATTRIBUTES}, and {@code ENTITY_EFFECT}.
 */
public final class AntiEspInterceptor extends PacketListenerAbstract {

    /** Entity synced air-ticks index across MC 1.17 through 26.4+. */
    public static final int   ENTITY_AIR_TICKS_INDEX        = 1;
    public static final int   DEFAULT_AIR_TICKS             = 300;
    /** LivingEntity synced health data index across MC 1.17 through 26.4+. */
    public static final int   LIVING_ENTITY_HEALTH_INDEX    = 9;
    /** Player synced absorption hearts float index on MC 1.21.0-1.21.8 (pre-Avatar). */
    public static final int   PLAYER_ABSORPTION_INDEX_LEGACY = 15;
    /** Player synced absorption hearts float index on MC 1.21.9+ / 26.x (post-Avatar insertion). */
    public static final int   PLAYER_ABSORPTION_INDEX_MODERN = 17;
    /** Default constant retained for backward API compatibility. */
    public static final int   PLAYER_ABSORPTION_INDEX       = PLAYER_ABSORPTION_INDEX_MODERN;
    public static final float MASKED_HEALTH_VALUE           = 20.0f;
    public static final int   MASKED_EFFECT_DURATION_TICKS  = 200;

    private static final long LOG_COOLDOWN_MS    = 5_000L;
    private static final int  MAX_LOG_CACHE_SIZE = 1_024;

    private final AntiSeedCrackerRuntime runtime;
    private final Map<UUID, Integer> playerEntityIds = new ConcurrentHashMap<>();
    private final Map<Integer, UUID> entityIdToPlayer = new ConcurrentHashMap<>();
    private final Map<String, Long> lastLogMs = new ConcurrentHashMap<>();
    private final LongAdder scrubbedPacketCount = new LongAdder();

    public AntiEspInterceptor(AntiSeedCrackerRuntime runtime) {
        super(PacketListenerPriority.HIGHEST);
        this.runtime = runtime;
    }

    /**
     * Resolves the synced {@code Player.DATA_PLAYER_ABSORPTION_ID} metadata index for the active
     * server version: {@code 15} on MC 1.21.0-1.21.8, {@code 17} on MC 1.21.9+ / 26.x where
     * {@code Avatar extends LivingEntity} inserted 2 fields at indices 15 and 16.
     */
    public static int playerAbsorptionIndex(ServerVersion serverVersion) {
        if (serverVersion != null && serverVersion.isOlderThan(ServerVersion.V_1_21_9)) {
            return PLAYER_ABSORPTION_INDEX_LEGACY;
        }
        return PLAYER_ABSORPTION_INDEX_MODERN;
    }

    public void registerPlayerEntityId(UUID uuid, int entityId) {
        if (uuid == null || entityId <= 0) return;
        Integer previous = playerEntityIds.put(uuid, entityId);
        if (previous != null && previous != entityId) {
            entityIdToPlayer.remove(previous, uuid);
        }
        entityIdToPlayer.put(entityId, uuid);
    }

    public void removePlayer(UUID uuid) {
        if (uuid == null) return;
        Integer previous = playerEntityIds.remove(uuid);
        if (previous != null) {
            entityIdToPlayer.remove(previous, uuid);
        }
    }

    public void clearAll() {
        playerEntityIds.clear();
        entityIdToPlayer.clear();
        lastLogMs.clear();
    }

    public long getScrubbedPacketCount() {
        return scrubbedPacketCount.sum();
    }

    public boolean isTrackedPlayerEntityId(int entityId) {
        return entityIdToPlayer.containsKey(entityId);
    }

    /**
     * Returns true when scrubbing should be skipped for {@code entityId} because it is the recipient
     * themselves or because the recipient's own entity ID is not yet known and {@code entityId}
     * belongs to a tracked player (preventing accidental self-scrubbing during join/proxy races).
     */
    public static boolean shouldSkipScrubForTarget(int selfId, int entityId, boolean isTrackedPlayer) {
        if (selfId > 0 && entityId == selfId) {
            return true;
        }
        return selfId <= 0 && isTrackedPlayer;
    }

    @Override
    public void onUserDisconnect(UserDisconnectEvent event) {
        User user = event.getUser();
        if (user != null && user.getUUID() != null) {
            removePlayer(user.getUUID());
        }
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.isCancelled()) return;
        var type = event.getPacketType();
        if (type == PacketType.Play.Server.JOIN_GAME) {
            handleJoinGame(event);
            return;
        }
        if (type != PacketType.Play.Server.ENTITY_EQUIPMENT
                && type != PacketType.Play.Server.ENTITY_METADATA
                && type != PacketType.Play.Server.BLOCK_ENTITY_DATA
                && type != PacketType.Play.Server.CHUNK_DATA
                && type != PacketType.Play.Server.UPDATE_ATTRIBUTES
                && type != PacketType.Play.Server.ENTITY_EFFECT) {
            return;
        }

        var cfg = runtime.getCoreConfig();
        if (!cfg.isAntiEspEnabled()) return;

        if (type == PacketType.Play.Server.ENTITY_EQUIPMENT && cfg.isAntiEspObfuscateEquipment()) {
            handleEntityEquipment(event, cfg.isAntiEspStripCustomData(),
                    cfg.isAntiEspSanitizeEquipmentCount(), cfg.isAntiEspPreserveElytraDamage());
        } else if (type == PacketType.Play.Server.ENTITY_METADATA
                && (cfg.isAntiEspScrubDroppedItems() || cfg.isAntiEspMaskOtherPlayerHealth()
                    || cfg.isAntiEspScrubAbsorptionAndAir())) {
            handleEntityMetadata(event, cfg.isAntiEspScrubDroppedItems(),
                    cfg.isAntiEspMaskOtherPlayerHealth(), cfg.isAntiEspQuantizedHealth(),
                    cfg.isAntiEspScrubAbsorptionAndAir(), cfg.isAntiEspStripCustomData());
        } else if (type == PacketType.Play.Server.BLOCK_ENTITY_DATA && cfg.isAntiEspStripBlockEntityLootSeed()) {
            handleBlockEntityData(event);
        } else if (type == PacketType.Play.Server.CHUNK_DATA && cfg.isAntiEspStripBlockEntityLootSeed()) {
            handleChunkData(event);
        } else if (type == PacketType.Play.Server.UPDATE_ATTRIBUTES && cfg.isAntiEspMaskOtherPlayerAttributes()) {
            handleUpdateAttributes(event);
        } else if (type == PacketType.Play.Server.ENTITY_EFFECT && cfg.isAntiEspScrubPotionEffects()) {
            handleEntityEffect(event);
        }
    }

    private void handleJoinGame(PacketSendEvent event) {
        User user = event.getUser();
        UUID uuid = user != null ? user.getUUID() : null;
        if (uuid == null) return;
        try {
            WrapperPlayServerJoinGame wrapper = new WrapperPlayServerJoinGame(event);
            registerPlayerEntityId(uuid, wrapper.getEntityId());
        } catch (Exception ignored) {
        } finally {
            event.setLastUsedWrapper(null);
        }
    }

    private void handleEntityEquipment(PacketSendEvent event, boolean stripCustomData,
                                       boolean sanitizeCount, boolean preserveElytraDamage) {
        try {
            WrapperPlayServerEntityEquipment wrapper = new WrapperPlayServerEntityEquipment(event);
            int targetEntityId = wrapper.getEntityId();
            int selfId = resolveSelfEntityId(event.getUser());
            if (shouldSkipScrubForTarget(selfId, targetEntityId, isTrackedPlayerEntityId(targetEntityId))) {
                event.setLastUsedWrapper(null);
                return;
            }

            List<Equipment> equipment = wrapper.getEquipment();
            if (equipment == null || equipment.isEmpty()) {
                event.setLastUsedWrapper(null);
                return;
            }

            boolean modified = false;
            for (Equipment eq : equipment) {
                if (eq != null && scrubEquipmentItem(eq.getItem(), stripCustomData, sanitizeCount, preserveElytraDamage)) {
                    modified = true;
                }
            }

            if (modified) {
                wrapper.setEquipment(equipment);
                event.markForReEncode(true);
                scrubbedPacketCount.increment();
                logScrubbedRateLimited(event.getUser(), "ENTITY_EQUIPMENT",
                        "Scrubbed durability/enchantment/container ESP data on entity #" + wrapper.getEntityId());
            } else {
                event.setLastUsedWrapper(null);
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            event.markForReEncode(false);
            runtime.getLogger().fine("[ASC] AntiEspInterceptor ENTITY_EQUIPMENT skipped: " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private void handleEntityMetadata(PacketSendEvent event, boolean scrubItems,
                                      boolean maskOtherPlayerHealth, boolean quantizedHealth,
                                      boolean scrubAbsorptionAndAir, boolean stripCustomData) {
        try {
            WrapperPlayServerEntityMetadata wrapper = new WrapperPlayServerEntityMetadata(event);
            int entityId = wrapper.getEntityId();
            int selfId = resolveSelfEntityId(event.getUser());
            boolean isTrackedPlayer = isTrackedPlayerEntityId(entityId);
            if (shouldSkipScrubForTarget(selfId, entityId, isTrackedPlayer)) {
                event.setLastUsedWrapper(null);
                return;
            }

            List<EntityData<?>> metadata = wrapper.getEntityMetadata();
            if (metadata == null || metadata.isEmpty()) {
                event.setLastUsedWrapper(null);
                return;
            }

            boolean isOtherPlayer = isTrackedPlayer;
            int absorptionIdx = playerAbsorptionIndex(event.getServerVersion());
            boolean modified = false;

            for (EntityData<?> data : metadata) {
                if (data == null) continue;
                if (scrubItems) {
                    if (data.getType() == EntityDataTypes.ITEMSTACK && data.getValue() instanceof ItemStack stack) {
                        if (scrubMetadataItem(stack, stripCustomData)) modified = true;
                    } else if (data.getType() == EntityDataTypes.OPTIONAL_ITEMSTACK
                            && data.getValue() instanceof Optional<?> opt
                            && opt.isPresent()
                            && opt.get() instanceof ItemStack stack) {
                        if (scrubMetadataItem(stack, stripCustomData)) modified = true;
                    }
                }
                if (isOtherPlayer && maskOtherPlayerHealth
                        && data.getIndex() == LIVING_ENTITY_HEALTH_INDEX
                        && data.getType() == EntityDataTypes.FLOAT
                        && data.getValue() instanceof Float health) {
                    Float masked = maskOtherPlayerHealth(health, quantizedHealth, entityId);
                    if (masked != null) {
                        ((EntityData<Float>) data).setValue(masked);
                        modified = true;
                    }
                }
                if (isOtherPlayer && scrubAbsorptionAndAir) {
                    if (data.getIndex() == absorptionIdx
                            && data.getType() == EntityDataTypes.FLOAT
                            && data.getValue() instanceof Float absorption
                            && absorption > 0.0f) {
                        ((EntityData<Float>) data).setValue(0.0f);
                        modified = true;
                    } else if (data.getIndex() == ENTITY_AIR_TICKS_INDEX
                            && data.getType() == EntityDataTypes.INT
                            && data.getValue() instanceof Integer air
                            && air < DEFAULT_AIR_TICKS) {
                        ((EntityData<Integer>) data).setValue(DEFAULT_AIR_TICKS);
                        modified = true;
                    }
                }
            }

            if (modified) {
                wrapper.setEntityMetadata(metadata);
                event.markForReEncode(true);
                scrubbedPacketCount.increment();
                logScrubbedRateLimited(event.getUser(), "ENTITY_METADATA",
                        "Scrubbed entity metadata ESP payload on entity #" + entityId);
            } else {
                event.setLastUsedWrapper(null);
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            event.markForReEncode(false);
            runtime.getLogger().fine("[ASC] AntiEspInterceptor ENTITY_METADATA skipped: " + e.getMessage());
        }
    }

    private void handleBlockEntityData(PacketSendEvent event) {
        try {
            WrapperPlayServerBlockEntityData wrapper = new WrapperPlayServerBlockEntityData(event);
            NBTCompound nbt = wrapper.getNBT();
            if (scrubBlockEntityNbt(nbt)) {
                wrapper.setNBT(nbt);
                event.markForReEncode(true);
                scrubbedPacketCount.increment();
                logScrubbedRateLimited(event.getUser(), "BLOCK_ENTITY_DATA",
                        "Stripped LootTable/LootTableSeed from outbound block entity NBT");
            } else {
                event.setLastUsedWrapper(null);
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            event.markForReEncode(false);
            runtime.getLogger().fine("[ASC] AntiEspInterceptor BLOCK_ENTITY_DATA skipped: " + e.getMessage());
        }
    }

    private void handleChunkData(PacketSendEvent event) {
        try {
            WrapperPlayServerChunkData wrapper = new WrapperPlayServerChunkData(event);
            Column column = wrapper.getColumn();
            if (column == null) {
                event.setLastUsedWrapper(null);
                return;
            }
            TileEntity[] tileEntities = column.getTileEntities();
            if (tileEntities == null || tileEntities.length == 0) {
                event.setLastUsedWrapper(null);
                return;
            }
            boolean modified = false;
            for (TileEntity te : tileEntities) {
                if (te != null && scrubBlockEntityNbt(te.getNBT())) {
                    modified = true;
                }
            }
            if (modified) {
                event.markForReEncode(true);
                scrubbedPacketCount.increment();
                logScrubbedRateLimited(event.getUser(), "CHUNK_DATA",
                        "Stripped inline tile-entity LootTable/LootTableSeed from outbound CHUNK_DATA");
            } else {
                event.setLastUsedWrapper(null);
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            event.markForReEncode(false);
            runtime.getLogger().fine("[ASC] AntiEspInterceptor CHUNK_DATA skipped: " + e.getMessage());
        }
    }

    private void handleUpdateAttributes(PacketSendEvent event) {
        try {
            WrapperPlayServerUpdateAttributes wrapper = new WrapperPlayServerUpdateAttributes(event);
            int entityId = wrapper.getEntityId();
            int selfId = resolveSelfEntityId(event.getUser());
            boolean isTrackedPlayer = isTrackedPlayerEntityId(entityId);
            if (!isTrackedPlayer || shouldSkipScrubForTarget(selfId, entityId, true)) {
                event.setLastUsedWrapper(null);
                return;
            }

            List<Property> props = wrapper.getProperties();
            if (props == null || props.isEmpty()) {
                event.setLastUsedWrapper(null);
                return;
            }

            List<Property> filtered = null;
            for (int i = 0; i < props.size(); i++) {
                Property p = props.get(i);
                if (isSensitivePlayerAttribute(p)) {
                    if (filtered == null) {
                        filtered = new ArrayList<>(props.subList(0, i));
                    }
                } else if (filtered != null) {
                    filtered.add(p);
                }
            }

            if (filtered != null) {
                if (filtered.isEmpty()) {
                    event.setCancelled(true);
                    event.setLastUsedWrapper(null);
                } else {
                    wrapper.setProperties(filtered);
                    event.markForReEncode(true);
                }
                scrubbedPacketCount.increment();
                logScrubbedRateLimited(event.getUser(), "UPDATE_ATTRIBUTES",
                        "Masked combat attributes on player entity #" + entityId);
            } else {
                event.setLastUsedWrapper(null);
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            event.markForReEncode(false);
            runtime.getLogger().fine("[ASC] AntiEspInterceptor UPDATE_ATTRIBUTES skipped: " + e.getMessage());
        }
    }

    private void handleEntityEffect(PacketSendEvent event) {
        try {
            WrapperPlayServerEntityEffect wrapper = new WrapperPlayServerEntityEffect(event);
            int entityId = wrapper.getEntityId();
            int selfId = resolveSelfEntityId(event.getUser());
            boolean isTrackedPlayer = isTrackedPlayerEntityId(entityId);
            if (!isTrackedPlayer || shouldSkipScrubForTarget(selfId, entityId, true)) {
                event.setLastUsedWrapper(null);
                return;
            }
            boolean modified = false;
            if (wrapper.getEffectAmplifier() != 0) {
                wrapper.setEffectAmplifier(0);
                modified = true;
            }
            int rawDuration = wrapper.getEffectDurationTicks();
            int effectId = 0;
            try {
                if (wrapper.getPotionType() != null) {
                    effectId = wrapper.getPotionType().getId(wrapper.getClientVersion());
                }
            } catch (Exception ignored) {}
            int maskedDuration = maskEffectDurationTicks(entityId, effectId, rawDuration);
            if (maskedDuration != rawDuration) {
                wrapper.setEffectDurationTicks(maskedDuration);
                modified = true;
            }
            if (modified) {
                event.markForReEncode(true);
                scrubbedPacketCount.increment();
                logScrubbedRateLimited(event.getUser(), "ENTITY_EFFECT",
                        "Masked potion amplifier/duration on player entity #" + entityId);
            } else {
                event.setLastUsedWrapper(null);
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            event.markForReEncode(false);
            runtime.getLogger().fine("[ASC] AntiEspInterceptor ENTITY_EFFECT skipped: " + e.getMessage());
        }
    }

    private int resolveSelfEntityId(User user) {
        if (user == null) return -1;
        int id = user.getEntityId();
        if (id > 0) return id;
        UUID uuid = user.getUUID();
        if (uuid != null) {
            Integer tracked = playerEntityIds.get(uuid);
            if (tracked != null) return tracked;
        }
        return -1;
    }

    public static boolean scrubEquipmentItem(ItemStack item, boolean stripCustomData) {
        return scrubEquipmentItem(item, stripCustomData, true, true);
    }

    public static boolean scrubEquipmentItem(ItemStack item, boolean stripCustomData,
                                             boolean sanitizeCount, boolean preserveElytraDamage) {
        if (item == null || item.isEmpty()) return false;
        boolean isElytra = preserveElytraDamage && isElytraItem(item);
        boolean modified = scrubEquipmentComponents(item.getComponents(), stripCustomData, isElytra);
        if (sanitizeCount && item.getAmount() > 1) {
            item.setAmount(1);
            modified = true;
        }
        return modified;
    }

    private static boolean isElytraItem(ItemStack item) {
        try {
            var type = item.getType();
            if (type == null || type.getName() == null) return false;
            String key = type.getName().getKey();
            return "elytra".equalsIgnoreCase(key);
        } catch (Exception ignored) {
            return false;
        }
    }

    public static boolean scrubEquipmentComponents(PatchableComponentMap components, boolean stripCustomData) {
        return scrubEquipmentComponents(components, stripCustomData, false);
    }

    public static boolean scrubEquipmentComponents(PatchableComponentMap components, boolean stripCustomData,
                                                   boolean preserveDamage) {
        if (components == null) return false;
        boolean modified = false;

        if (!preserveDamage && components.has(ComponentTypes.DAMAGE)) {
            components.unset(ComponentTypes.DAMAGE);
            modified = true;
        }

        if (components.has(ComponentTypes.ENCHANTMENTS)) {
            var enchOpt = components.getOptional(ComponentTypes.ENCHANTMENTS);
            boolean hasVisibleEnchants = enchOpt.isPresent()
                    && enchOpt.get().getEnchantments() != null
                    && !enchOpt.get().getEnchantments().isEmpty();
            components.unset(ComponentTypes.ENCHANTMENTS);
            if (hasVisibleEnchants && !components.has(ComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)) {
                components.set(ComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, Boolean.TRUE);
            }
            modified = true;
        }

        if (components.has(ComponentTypes.STORED_ENCHANTMENTS)) {
            components.unset(ComponentTypes.STORED_ENCHANTMENTS);
            modified = true;
        }

        if (scrubSharedSensitiveComponents(components, stripCustomData)) {
            modified = true;
        }
        return modified;
    }

    public static boolean scrubMetadataItem(ItemStack item, boolean stripCustomData) {
        if (item == null || item.isEmpty()) return false;
        return scrubMetadataComponents(item.getComponents(), stripCustomData);
    }

    public static boolean scrubMetadataComponents(PatchableComponentMap components, boolean stripCustomData) {
        if (components == null) return false;
        return scrubSharedSensitiveComponents(components, stripCustomData);
    }

    private static boolean scrubSharedSensitiveComponents(PatchableComponentMap components, boolean stripCustomData) {
        boolean modified = false;
        if (components.has(ComponentTypes.LODESTONE_TRACKER)) {
            components.unset(ComponentTypes.LODESTONE_TRACKER);
            modified = true;
        }
        if (components.has(ComponentTypes.CONTAINER)) {
            components.unset(ComponentTypes.CONTAINER);
            modified = true;
        }
        if (components.has(ComponentTypes.BUNDLE_CONTENTS)) {
            components.unset(ComponentTypes.BUNDLE_CONTENTS);
            modified = true;
        }
        if (components.has(ComponentTypes.CONTAINER_LOOT)) {
            components.unset(ComponentTypes.CONTAINER_LOOT);
            modified = true;
        }
        if (stripCustomData && components.has(ComponentTypes.CUSTOM_DATA)) {
            components.unset(ComponentTypes.CUSTOM_DATA);
            modified = true;
        }
        return modified;
    }

    public static boolean scrubBlockEntityNbt(NBTCompound nbt) {
        return scrubBlockEntityNbt(nbt, 0);
    }

    private static boolean scrubBlockEntityNbt(NBTCompound nbt, int depth) {
        if (nbt == null || depth > 6) return false;
        boolean modified = false;
        if (nbt.contains("LootTable")) {
            nbt.removeTag("LootTable");
            modified = true;
        }
        if (nbt.contains("LootTableSeed")) {
            nbt.removeTag("LootTableSeed");
            modified = true;
        }
        if (nbt.contains("loot_table")) {
            nbt.removeTag("loot_table");
            modified = true;
        }
        if (nbt.contains("loot_table_seed")) {
            nbt.removeTag("loot_table_seed");
            modified = true;
        }
        if (nbt.contains("minecraft:container_loot")) {
            nbt.removeTag("minecraft:container_loot");
            modified = true;
        }
        if (nbt.contains("minecraft:lodestone_tracker")) {
            nbt.removeTag("minecraft:lodestone_tracker");
            modified = true;
        }
        // Scrub nested item compounds (e.g., MC 26.4.1 minecraft:shelf displayed items, Paper #14614)
        for (String nestedKey : new String[]{"item", "Item", "components", "tag"}) {
            if (nbt.contains(nestedKey)) {
                var child = nbt.getCompoundTagOrNull(nestedKey);
                if (child != null && scrubBlockEntityNbt(child, depth + 1)) {
                    modified = true;
                }
            }
        }
        for (String listKey : new String[]{"Items", "items"}) {
            if (nbt.contains(listKey)) {
                var list = nbt.getCompoundListTagOrNull(listKey);
                if (list != null) {
                    for (int i = 0; i < list.size(); i++) {
                        NBTCompound entry = list.getTag(i);
                        if (entry != null && scrubBlockEntityNbt(entry, depth + 1)) {
                            modified = true;
                        }
                    }
                }
            }
        }
        return modified;
    }

    public static Float maskOtherPlayerHealth(float health) {
        return maskOtherPlayerHealth(health, false);
    }

    public static Float maskOtherPlayerHealth(float health, boolean quantized) {
        if (health <= 0.0f || Float.isNaN(health)) return null;
        float target;
        if (!quantized) {
            target = MASKED_HEALTH_VALUE;
        } else if (health > 14.0f) {
            target = 20.0f;
        } else if (health > 7.0f) {
            target = 14.0f;
        } else {
            target = 8.0f;
        }
        if (Math.abs(health - target) < 0.001f) return null;
        return target;
    }

    public static Float maskOtherPlayerHealth(float health, boolean quantized, int entityId) {
        if (!quantized || health <= 0.0f || Float.isNaN(health)) {
            return maskOtherPlayerHealth(health, quantized);
        }
        long mix = splitMix64(((long) entityId) * 0x9E3779B97F4A7C15L);
        float target;
        if (health > 14.0f) {
            target = 20.0f;
        } else if (health > 7.0f) {
            int halfHeartSteps = (int) (Math.floorMod(mix, 6L)); // 0..5 -> 13.0..15.5
            target = 13.0f + (halfHeartSteps * 0.5f);
        } else {
            int halfHeartSteps = (int) (Math.floorMod(mix >>> 8, 7L)); // 0..6 -> 6.5..9.5
            target = 6.5f + (halfHeartSteps * 0.5f);
        }
        if (Math.abs(health - target) < 0.001f) return null;
        return target;
    }

    public static int maskEffectDurationTicks(int entityId, int effectId, int rawDuration) {
        if (rawDuration <= 0) return rawDuration;
        long seed = (((long) entityId) << 32) ^ (effectId & 0xFFFFFFFFL);
        long mix = splitMix64(seed ^ 0xD1B54A32D192ED03L);
        return 220 + (int) Math.floorMod(mix, 741L);
    }

    private static long splitMix64(long z) {
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public static boolean isSensitivePlayerAttribute(Property property) {
        if (property == null) return false;
        Attribute attr = property.getAttribute();
        return attr != null && attr.getName() != null
                && isSensitivePlayerAttributeKey(attr.getName().toString());
    }

    public static boolean isSensitivePlayerAttributeKey(String rawKey) {
        if (rawKey == null || rawKey.isEmpty()) return false;
        String key = rawKey.toLowerCase(Locale.ROOT);
        int colon = key.indexOf(':');
        if (colon >= 0) key = key.substring(colon + 1);
        return key.equals("max_health")
                || key.equals("generic.max_health")
                || key.equals("armor")
                || key.equals("generic.armor")
                || key.equals("armor_toughness")
                || key.equals("generic.armor_toughness")
                || key.equals("attack_damage")
                || key.equals("generic.attack_damage")
                || key.equals("attack_speed")
                || key.equals("generic.attack_speed")
                || key.equals("luck")
                || key.equals("generic.luck");
    }

    private void logScrubbedRateLimited(User user, String channel, String detail) {
        DatabaseManager db = runtime.getDatabaseManager();
        if (db == null || !runtime.getCoreConfig().isDatabaseLogEvents()) return;
        String uuidStr = (user != null && user.getUUID() != null) ? user.getUUID().toString() : "unknown";
        String name = (user != null && user.getName() != null) ? user.getName() : "unknown";
        String rateKey = uuidStr + ":" + channel;
        long now = System.currentTimeMillis();
        Long prev = lastLogMs.get(rateKey);
        if (prev != null && (now - prev) < LOG_COOLDOWN_MS) return;
        if (lastLogMs.size() >= MAX_LOG_CACHE_SIZE) {
            lastLogMs.entrySet().removeIf(e -> (now - e.getValue()) >= LOG_COOLDOWN_MS);
            if (lastLogMs.size() >= MAX_LOG_CACHE_SIZE) {
                lastLogMs.clear();
            }
        }
        lastLogMs.put(rateKey, now);
        db.logEvent(DatabaseManager.EventType.ANTI_ESP_SCRUBBED, uuidStr, name, "", detail);
    }
}
