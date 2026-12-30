package me.sunsetrqsv.antiseedcracker.packets;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.event.UserDisconnectEvent;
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
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerJoinGame;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateAttributes;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateAttributes.Property;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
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
 * Netty-level Anti-ESP listener (Folia-safe, preserves vanilla visuals and death state).
 *
 * <p>Neutralizes client-side ESP and combat/storage-inspection cheats without ever calling
 * Bukkit world/entity methods on Netty threads:
 * <ul>
 *   <li><b>{@code ENTITY_EQUIPMENT}</b>: strips {@code DAMAGE} (durability), {@code ENCHANTMENTS}
 *       (preserving visual shimmer via {@code ENCHANTMENT_GLINT_OVERRIDE=true}),
 *       {@code STORED_ENCHANTMENTS}, {@code LODESTONE_TRACKER}, {@code CONTAINER},
 *       {@code BUNDLE_CONTENTS}, and {@code CONTAINER_LOOT} on non-self entities.</li>
 *   <li><b>{@code ENTITY_METADATA}</b>: scrubs {@code LODESTONE_TRACKER}, {@code CONTAINER},
 *       {@code BUNDLE_CONTENTS}, and {@code CONTAINER_LOOT} on dropped items / item frames, and
 *       optionally masks other players' {@code HEALTH} float metadata (index 9) to {@code 20.0f}
 *       while preserving {@code 0.0f} death state.</li>
 *   <li><b>{@code UPDATE_ATTRIBUTES}</b>: strips {@code max_health}, {@code armor}, and
 *       {@code armor_toughness} on other tracked players while preserving movement/scale/physics
 *       attributes.</li>
 *   <li><b>{@code BLOCK_ENTITY_DATA}</b>: strips {@code LootTable} and {@code LootTableSeed}
 *       from outbound block-entity NBT so unopened chest/vault/archaeology loot seeds never
 *       reach the client.</li>
 * </ul>
 */
public final class AntiEspInterceptor extends PacketListenerAbstract {

    /** Entity synced air-ticks index across MC 1.17 through 26.4+. */
    public static final int   ENTITY_AIR_TICKS_INDEX        = 1;
    public static final int   DEFAULT_AIR_TICKS             = 300;
    /** LivingEntity synced health data index across MC 1.17 through 26.4+. */
    public static final int   LIVING_ENTITY_HEALTH_INDEX    = 9;
    /** Player synced absorption hearts float index on MC 1.21+ / 26.x. */
    public static final int   PLAYER_ABSORPTION_INDEX       = 15;
    public static final float MASKED_HEALTH_VALUE           = 20.0f;
    public static final int   MASKED_EFFECT_DURATION_TICKS  = 200;

    private static final long LOG_COOLDOWN_MS    = 5_000L;
    private static final int  MAX_LOG_CACHE_SIZE = 1_024;

    private final AntiSeedCrackerPlugin plugin;
    private final Map<UUID, Integer> playerEntityIds = new ConcurrentHashMap<>();
    private final Set<Integer> trackedPlayerEntityIds = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> lastLogMs = new ConcurrentHashMap<>();
    private final LongAdder scrubbedPacketCount = new LongAdder();

    public AntiEspInterceptor(AntiSeedCrackerPlugin plugin) {
        super(PacketListenerPriority.HIGHEST);
        this.plugin = plugin;
    }

    public void registerPlayerEntityId(UUID uuid, int entityId) {
        if (uuid == null || entityId <= 0) return;
        Integer previous = playerEntityIds.put(uuid, entityId);
        if (previous != null && previous != entityId) {
            trackedPlayerEntityIds.remove(previous);
        }
        trackedPlayerEntityIds.add(entityId);
    }

    public void removePlayer(UUID uuid) {
        if (uuid == null) return;
        Integer previous = playerEntityIds.remove(uuid);
        if (previous != null) {
            trackedPlayerEntityIds.remove(previous);
        }
    }

    public void clearAll() {
        playerEntityIds.clear();
        trackedPlayerEntityIds.clear();
        lastLogMs.clear();
    }

    public long getScrubbedPacketCount() {
        return scrubbedPacketCount.sum();
    }

    public boolean isTrackedPlayerEntityId(int entityId) {
        return trackedPlayerEntityIds.contains(entityId);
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
                && type != PacketType.Play.Server.UPDATE_ATTRIBUTES
                && type != PacketType.Play.Server.ENTITY_EFFECT) {
            return;
        }

        var cfg = plugin.getPluginConfig();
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
            // Read-only capture: never force re-encode on JOIN_GAME from AntiEspInterceptor.
            event.setLastUsedWrapper(null);
        }
    }

    private void handleEntityEquipment(PacketSendEvent event, boolean stripCustomData,
                                       boolean sanitizeCount, boolean preserveElytraDamage) {
        try {
            WrapperPlayServerEntityEquipment wrapper = new WrapperPlayServerEntityEquipment(event);
            int selfId = resolveSelfEntityId(event.getUser());
            if (selfId > 0 && wrapper.getEntityId() == selfId) {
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
            plugin.getLogger().fine("[ASC] AntiEspInterceptor ENTITY_EQUIPMENT skipped: " + e.getMessage());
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
            if (selfId > 0 && entityId == selfId) {
                event.setLastUsedWrapper(null);
                return;
            }

            List<EntityData<?>> metadata = wrapper.getEntityMetadata();
            if (metadata == null || metadata.isEmpty()) {
                event.setLastUsedWrapper(null);
                return;
            }

            boolean isOtherPlayer = trackedPlayerEntityIds.contains(entityId);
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
                    if (data.getIndex() == PLAYER_ABSORPTION_INDEX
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
            plugin.getLogger().fine("[ASC] AntiEspInterceptor ENTITY_METADATA skipped: " + e.getMessage());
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
            plugin.getLogger().fine("[ASC] AntiEspInterceptor BLOCK_ENTITY_DATA skipped: " + e.getMessage());
        }
    }

    private void handleUpdateAttributes(PacketSendEvent event) {
        try {
            WrapperPlayServerUpdateAttributes wrapper = new WrapperPlayServerUpdateAttributes(event);
            int entityId = wrapper.getEntityId();
            int selfId = resolveSelfEntityId(event.getUser());
            if ((selfId > 0 && entityId == selfId) || !trackedPlayerEntityIds.contains(entityId)) {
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
            plugin.getLogger().fine("[ASC] AntiEspInterceptor UPDATE_ATTRIBUTES skipped: " + e.getMessage());
        }
    }


    private void handleEntityEffect(PacketSendEvent event) {
        try {
            WrapperPlayServerEntityEffect wrapper = new WrapperPlayServerEntityEffect(event);
            int entityId = wrapper.getEntityId();
            int selfId = resolveSelfEntityId(event.getUser());
            if ((selfId > 0 && entityId == selfId) || !trackedPlayerEntityIds.contains(entityId)) {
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
            plugin.getLogger().fine("[ASC] AntiEspInterceptor ENTITY_EFFECT skipped: " + e.getMessage());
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

    /**
     * Pure equipment-item ESP scrubber: strips durability, enchantments (preserving glint),
     * lodestone coordinates, and nested container/bundle/loot metadata.
     */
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

    /**
     * Pure metadata-item ESP scrubber for dropped items and item frames: strips lodestone
     * coordinates, shulker/bundle contents, and container loot seeds while preserving item visuals.
     */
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

    /**
     * Strips vanilla and snake-case loot table / loot seed tags from outbound block-entity NBT.
     */
    public static boolean scrubBlockEntityNbt(NBTCompound nbt) {
        if (nbt == null) return false;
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
        return modified;
    }

    /**
     * Masks living player health to {@link #MASKED_HEALTH_VALUE}, returning {@code null} when no
     * rewrite is needed (already dead {@code <= 0f} or already equal to the masked value).
     */
    public static Float maskOtherPlayerHealth(float health) {
        return maskOtherPlayerHealth(health, false);
    }

    /**
     * Masks living other-player health while ALWAYS preserving {@code <= 0.0f} death state.
     * In {@code quantized=true} mode, maps living HP into 3 coarse
     * plausible buckets ({@code 20.0f / 14.0f / 8.0f}) so attackers cannot read exact HP
     * yet never see the telltale "constant 20.0f after a visible crit" oracle.
     */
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

    /**
     * Per-entity quantized health masking. Avoids a uniform {20, 14, 8} fingerprint
     * across opponents by adding a stable half-heart offset derived from entityId.
     */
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

    /**
     * Masks positive potion durations into a stable, plausible [220, 960] tick range keyed by
     * (entityId, effectId) so every player does not broadcast an identical 200-tick fingerprint.
     */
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
        DatabaseManager db = plugin.getDatabaseManager();
        if (db == null || !plugin.getPluginConfig().isDatabaseLogEvents()) return;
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
