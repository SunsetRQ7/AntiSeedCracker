package me.sunsetrqsv.antiseedcracker.packets;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.component.ComponentTypes;
import com.github.retrooper.packetevents.protocol.component.builtin.item.BundleContents;
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemContainerContents;
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemMapDecorations;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.mapdecoration.MapDecorationType;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.Equipment;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.recipe.data.MerchantOffer;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMapData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMapData.MapDecoration;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMerchantOffers;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetCursorItem;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetPlayerInventory;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetSlot;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWindowItems;
import me.sunsetrqsv.antiseedcracker.common.AntiSeedCrackerRuntime;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 8-channel explorer and treasure map coordinate scrubber covering both legacy {@code filled_map}
 * (MC 1.21.0-26.2) and all 16 distinct MC 26.3+ Explorer Map item types ({@code ocean_monument_map},
 * {@code woodland_mansion_map}, {@code buried_trial_chambers_map}, {@code abandoned_camp_map}, etc.),
 * plus recursive scrubbing inside {@code BUNDLE_CONTENTS} and {@code CONTAINER} (Shulker boxes).
 */
public final class MapSeedInterceptor extends PacketListenerAbstract {

    private static final int  MAX_CONTAINER_DEPTH   = 4;
    private static final int  MAX_DECO_CACHE_SIZE   = 256;
    private static final int  MAX_TRACKED_MAP_IDS   = 1_024;
    private static final long TRACKED_MAP_ID_TTL_MS = 30L * 60L * 1000L;

    private static final Set<String> DISTINCT_EXPLORER_MAP_KEYS = Set.of(
            "ocean_monument_map",
            "woodland_mansion_map",
            "buried_trial_chambers_map",
            "jungle_pyramid_map",
            "swamp_hut_map",
            "desert_village_map",
            "plains_village_map",
            "savanna_village_map",
            "snowy_village_map",
            "taiga_village_map",
            "buried_treasure_map",
            "buried_ancient_city_map",
            "buried_mineshaft_map",
            "desert_pyramid_map",
            "abandoned_camp_map",
            "warm_ocean_ruins_map"
    );

    private static final Map<String, Boolean> STRUCTURE_DECO_CACHE = new ConcurrentHashMap<>();
    private final Map<Integer, Long> knownExplorerMapIds = new ConcurrentHashMap<>();

    private final AntiSeedCrackerRuntime runtime;

    public MapSeedInterceptor(AntiSeedCrackerRuntime runtime) {
        super(PacketListenerPriority.HIGHEST);
        this.runtime = runtime;
    }

    public static boolean isDistinctExplorerMapType(ItemType type) {
        if (type == null || type.getName() == null) return false;
        String key = type.getName().getKey();
        return key != null && DISTINCT_EXPLORER_MAP_KEYS.contains(key.toLowerCase(Locale.ROOT));
    }

    public static boolean isDistinctExplorerMapKey(String key) {
        if (key == null || key.isBlank()) return false;
        String norm = key.trim().toLowerCase(Locale.ROOT);
        int colon = norm.indexOf(':');
        if (colon >= 0) norm = norm.substring(colon + 1);
        return DISTINCT_EXPLORER_MAP_KEYS.contains(norm);
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.isCancelled()) return;
        var type = event.getPacketType();
        if (type != PacketType.Play.Server.MAP_DATA
                && type != PacketType.Play.Server.SET_SLOT
                && type != PacketType.Play.Server.WINDOW_ITEMS
                && type != PacketType.Play.Server.SET_CURSOR_ITEM
                && type != PacketType.Play.Server.SET_PLAYER_INVENTORY
                && type != PacketType.Play.Server.MERCHANT_OFFERS
                && type != PacketType.Play.Server.ENTITY_METADATA
                && type != PacketType.Play.Server.ENTITY_EQUIPMENT) {
            return;
        }

        var cfg = runtime.getCoreConfig();
        if (!cfg.isTreasureMapProtectionEnabled()) return;

        if (type == PacketType.Play.Server.MAP_DATA) {
            handleMapData(event);
        } else if (type == PacketType.Play.Server.SET_SLOT && cfg.isTreasureMapScrubItemComponents()) {
            handleSetSlot(event);
        } else if (type == PacketType.Play.Server.WINDOW_ITEMS && cfg.isTreasureMapScrubItemComponents()) {
            handleWindowItems(event);
        } else if (type == PacketType.Play.Server.SET_CURSOR_ITEM && cfg.isTreasureMapScrubItemComponents()) {
            handleSetCursorItem(event);
        } else if (type == PacketType.Play.Server.SET_PLAYER_INVENTORY && cfg.isTreasureMapScrubItemComponents()) {
            handleSetPlayerInventory(event);
        } else if (type == PacketType.Play.Server.MERCHANT_OFFERS && cfg.isTreasureMapScrubMerchantOffers()) {
            handleMerchantOffers(event);
        } else if (type == PacketType.Play.Server.ENTITY_METADATA && cfg.isTreasureMapScrubEntityMetadata()) {
            handleEntityMetadata(event);
        } else if (type == PacketType.Play.Server.ENTITY_EQUIPMENT && cfg.isTreasureMapScrubEntityMetadata()) {
            handleEntityEquipment(event);
        }
    }

    public void rememberExplorerMapId(int mapId) {
        long now = System.currentTimeMillis();
        if (knownExplorerMapIds.size() >= MAX_TRACKED_MAP_IDS) {
            knownExplorerMapIds.entrySet().removeIf(e -> (now - e.getValue()) > TRACKED_MAP_ID_TTL_MS);
            if (knownExplorerMapIds.size() >= MAX_TRACKED_MAP_IDS) {
                knownExplorerMapIds.clear();
            }
        }
        knownExplorerMapIds.put(mapId, now);
    }

    public boolean isKnownExplorerMapId(int mapId) {
        Long ts = knownExplorerMapIds.get(mapId);
        if (ts == null) return false;
        if ((System.currentTimeMillis() - ts) > TRACKED_MAP_ID_TTL_MS) {
            knownExplorerMapIds.remove(mapId, ts);
            return false;
        }
        return true;
    }

    public void clearTrackedMapIds() {
        knownExplorerMapIds.clear();
    }

    private void handleMapData(PacketSendEvent event) {
        try {
            WrapperPlayServerMapData wrapper = new WrapperPlayServerMapData(event);
            int mapId = wrapper.getMapId();
            List<MapDecoration> decorations = wrapper.getDecorations();
            boolean scrubPixels = runtime.getCoreConfig().isTreasureMapScrubMapPixels();
            boolean hasDecorations = decorations != null && !decorations.isEmpty();

            if (!hasDecorations) {
                if (scrubPixels && isKnownExplorerMapId(mapId)) {
                    byte[] pixels = wrapper.getData();
                    if (pixels != null && pixels.length > 0) {
                        Arrays.fill(pixels, (byte) 0);
                        wrapper.setData(pixels);
                        event.markForReEncode(true);
                        return;
                    }
                }
                event.setLastUsedWrapper(null);
                return;
            }

            long salt = runtime.getSeedManager().getSessionSalt();
            boolean modified = false;

            for (MapDecoration deco : decorations) {
                if (deco != null && isStructureDecoration(deco.getType())) {
                    byte origX = deco.getX();
                    byte origY = deco.getY();
                    String typeName = deco.getType().getName().toString();
                    deco.setX(fakeCoordinate(salt, mapId, typeName, origX, origY, false));
                    deco.setY(fakeCoordinate(salt, mapId, typeName, origX, origY, true));
                    modified = true;
                }
            }

            if (modified) {
                rememberExplorerMapId(mapId);
                wrapper.setDecorations(decorations);
                if (scrubPixels) {
                    byte[] pixels = wrapper.getData();
                    if (pixels != null && pixels.length > 0) {
                        Arrays.fill(pixels, (byte) 0);
                        wrapper.setData(pixels);
                    }
                }
                event.markForReEncode(true);
                if (runtime.getDatabaseManager() != null && runtime.getCoreConfig().isDatabaseLogEvents()) {
                    logScramble(event, "MAP_DATA markers scrambled (map #" + mapId + ")");
                }
            } else {
                event.setLastUsedWrapper(null);
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            runtime.getLogger().fine("[ASC] MapSeedInterceptor MAP_DATA skipped: " + e.getMessage());
        }
    }

    private void handleSetSlot(PacketSendEvent event) {
        try {
            WrapperPlayServerSetSlot wrapper = new WrapperPlayServerSetSlot(event);
            ItemStack item = wrapper.getItem();
            if (scrubItemTree(item, 0)) {
                wrapper.setItem(item);
                event.markForReEncode(true);
                logScramble(event, "SET_SLOT MAP_DECORATIONS scrubbed");
            } else {
                event.setLastUsedWrapper(null);
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            runtime.getLogger().fine("[ASC] MapSeedInterceptor SET_SLOT skipped: " + e.getMessage());
        }
    }

    private void handleWindowItems(PacketSendEvent event) {
        try {
            WrapperPlayServerWindowItems wrapper = new WrapperPlayServerWindowItems(event);
            boolean modified = false;
            List<ItemStack> items = wrapper.getItems();
            if (items != null) {
                for (ItemStack item : items) {
                    if (scrubItemTree(item, 0)) modified = true;
                }
            }
            Optional<ItemStack> carried = wrapper.getCarriedItem();
            if (carried.isPresent() && scrubItemTree(carried.get(), 0)) {
                modified = true;
            }
            if (modified) {
                if (items != null) wrapper.setItems(items);
                carried.ifPresent(wrapper::setCarriedItem);
                event.markForReEncode(true);
                logScramble(event, "WINDOW_ITEMS MAP_DECORATIONS scrubbed");
            } else {
                event.setLastUsedWrapper(null);
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            runtime.getLogger().fine("[ASC] MapSeedInterceptor WINDOW_ITEMS skipped: " + e.getMessage());
        }
    }

    private void handleSetCursorItem(PacketSendEvent event) {
        try {
            WrapperPlayServerSetCursorItem wrapper = new WrapperPlayServerSetCursorItem(event);
            ItemStack stack = wrapper.getStack();
            if (scrubItemTree(stack, 0)) {
                wrapper.setStack(stack);
                event.markForReEncode(true);
                logScramble(event, "SET_CURSOR_ITEM MAP_DECORATIONS scrubbed");
            } else {
                event.setLastUsedWrapper(null);
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            runtime.getLogger().fine("[ASC] MapSeedInterceptor SET_CURSOR_ITEM skipped: " + e.getMessage());
        }
    }

    private void handleSetPlayerInventory(PacketSendEvent event) {
        try {
            WrapperPlayServerSetPlayerInventory wrapper = new WrapperPlayServerSetPlayerInventory(event);
            ItemStack stack = wrapper.getStack();
            if (scrubItemTree(stack, 0)) {
                wrapper.setStack(stack);
                event.markForReEncode(true);
                logScramble(event, "SET_PLAYER_INVENTORY MAP_DECORATIONS scrubbed");
            } else {
                event.setLastUsedWrapper(null);
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            runtime.getLogger().fine("[ASC] MapSeedInterceptor SET_PLAYER_INVENTORY skipped: " + e.getMessage());
        }
    }

    private void handleMerchantOffers(PacketSendEvent event) {
        try {
            WrapperPlayServerMerchantOffers wrapper = new WrapperPlayServerMerchantOffers(event);
            List<MerchantOffer> offers = wrapper.getMerchantOffers();
            if (offers == null || offers.isEmpty()) { event.setLastUsedWrapper(null); return; }

            boolean modified = false;
            for (MerchantOffer offer : offers) {
                ItemStack out = offer.getOutputItem();
                if (scrubItemTree(out, 0)) {
                    offer.setOutputItem(out);
                    modified = true;
                }
            }
            if (modified) {
                wrapper.setMerchantOffers(offers);
                event.markForReEncode(true);
                logScramble(event, "MERCHANT_OFFERS explorer map preview scrubbed");
            } else {
                event.setLastUsedWrapper(null);
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            runtime.getLogger().fine("[ASC] MapSeedInterceptor MERCHANT_OFFERS skipped: " + e.getMessage());
        }
    }

    private void handleEntityMetadata(PacketSendEvent event) {
        try {
            WrapperPlayServerEntityMetadata wrapper = new WrapperPlayServerEntityMetadata(event);
            List<EntityData<?>> metadata = wrapper.getEntityMetadata();
            if (metadata == null || metadata.isEmpty()) { event.setLastUsedWrapper(null); return; }

            boolean modified = false;
            for (EntityData<?> data : metadata) {
                if (data.getType() == EntityDataTypes.ITEMSTACK && data.getValue() instanceof ItemStack stack) {
                    if (scrubItemTree(stack, 0)) modified = true;
                } else if (data.getType() == EntityDataTypes.OPTIONAL_ITEMSTACK
                        && data.getValue() instanceof Optional<?> opt
                        && opt.isPresent()
                        && opt.get() instanceof ItemStack stack) {
                    if (scrubItemTree(stack, 0)) modified = true;
                }
            }
            if (modified) {
                wrapper.setEntityMetadata(metadata);
                event.markForReEncode(true);
                logScramble(event, "ENTITY_METADATA explorer map scrubbed");
            } else {
                event.setLastUsedWrapper(null);
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            runtime.getLogger().fine("[ASC] MapSeedInterceptor ENTITY_METADATA skipped: " + e.getMessage());
        }
    }

    private void handleEntityEquipment(PacketSendEvent event) {
        try {
            WrapperPlayServerEntityEquipment wrapper = new WrapperPlayServerEntityEquipment(event);
            List<Equipment> equipment = wrapper.getEquipment();
            if (equipment == null || equipment.isEmpty()) { event.setLastUsedWrapper(null); return; }

            boolean modified = false;
            for (Equipment entry : equipment) {
                if (entry == null) continue;
                ItemStack item = entry.getItem();
                if (scrubItemTree(item, 0)) {
                    entry.setItem(item);
                    modified = true;
                }
            }
            if (modified) {
                wrapper.setEquipment(equipment);
                event.markForReEncode(true);
                logScramble(event, "ENTITY_EQUIPMENT explorer map scrubbed");
            } else {
                event.setLastUsedWrapper(null);
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            runtime.getLogger().fine("[ASC] MapSeedInterceptor ENTITY_EQUIPMENT skipped: " + e.getMessage());
        }
    }

    private boolean scrubItemTree(ItemStack item, int depth) {
        if (item == null || item.isEmpty() || depth > MAX_CONTAINER_DEPTH) return false;

        if (isDistinctExplorerMapType(item.getType())) {
            item.getComponent(ComponentTypes.MAP_ID).ifPresent(this::rememberExplorerMapId);
        }

        boolean modified = scrubDirectMapDecorations(item);
        if (depth == MAX_CONTAINER_DEPTH) return modified;

        Optional<BundleContents> bundleOpt = item.getComponent(ComponentTypes.BUNDLE_CONTENTS);
        if (bundleOpt.isPresent()) {
            BundleContents bundle = bundleOpt.get();
            List<ItemStack> nested = bundle.getItems();
            if (nested != null && !nested.isEmpty()) {
                boolean bundleChanged = false;
                for (ItemStack child : nested) {
                    if (child == null || child.isEmpty()) continue;
                    if (scrubItemTree(child, depth + 1)) bundleChanged = true;
                }
                if (bundleChanged) {
                    bundle.setItems(nested);
                    item.setComponent(ComponentTypes.BUNDLE_CONTENTS, bundle);
                    modified = true;
                }
            }
        }

        Optional<ItemContainerContents> containerOpt = item.getComponent(ComponentTypes.CONTAINER);
        if (containerOpt.isPresent()) {
            ItemContainerContents container = containerOpt.get();
            List<ItemStack> nested = container.getItems();
            if (nested != null && !nested.isEmpty()) {
                boolean containerChanged = false;
                for (ItemStack child : nested) {
                    if (child == null || child.isEmpty()) continue;
                    if (scrubItemTree(child, depth + 1)) containerChanged = true;
                }
                if (containerChanged) {
                    container.setItems(nested);
                    item.setComponent(ComponentTypes.CONTAINER, container);
                    modified = true;
                }
            }
        }

        return modified;
    }

    private boolean scrubDirectMapDecorations(ItemStack item) {
        Optional<ItemMapDecorations> opt = item.getComponent(ComponentTypes.MAP_DECORATIONS);
        if (opt.isEmpty()) return false;

        Map<String, ItemMapDecorations.Decoration> existing = opt.get().getDecorations();
        if (existing == null || existing.isEmpty()) return false;

        long salt = runtime.getSeedManager().getSessionSalt();
        int mapId = item.getComponent(ComponentTypes.MAP_ID).orElse(0);
        boolean modified = false;
        Map<String, ItemMapDecorations.Decoration> updated = new LinkedHashMap<>(existing.size());

        for (Map.Entry<String, ItemMapDecorations.Decoration> entry : existing.entrySet()) {
            ItemMapDecorations.Decoration deco = entry.getValue();
            if (deco != null && isStructureDecoration(deco.getType())) {
                String typeName = deco.getType().getName().toString();
                double fakeX = fakeWorldCoord(salt, mapId, typeName, deco.getX(), deco.getZ(), false);
                double fakeZ = fakeWorldCoord(salt, mapId, typeName, deco.getX(), deco.getZ(), true);
                updated.put(entry.getKey(), new ItemMapDecorations.Decoration(
                        deco.getType(), fakeX, fakeZ, deco.getRotation()));
                modified = true;
            } else {
                updated.put(entry.getKey(), deco);
            }
        }

        if (modified) {
            if (mapId != 0) rememberExplorerMapId(mapId);
            item.setComponent(ComponentTypes.MAP_DECORATIONS, new ItemMapDecorations(updated));
        }
        return modified;
    }

    private void logScramble(PacketSendEvent event, String detail) {
        DatabaseManager db = runtime.getDatabaseManager();
        if (db == null || !runtime.getCoreConfig().isDatabaseLogEvents()) return;
        User user = event.getUser();
        UUID uuid = user != null ? user.getUUID() : null;
        String name = user != null && user.getName() != null ? user.getName() : "unknown";
        db.logEvent(DatabaseManager.EventType.TREASURE_MAP_SCRAMBLED,
                uuid != null ? uuid.toString() : "", name, "packet", detail);
    }

    private static boolean isStructureDecoration(MapDecorationType type) {
        if (type == null || type.getName() == null) return false;
        return isStructureDecorationName(type.getName().toString());
    }

    public static boolean isStructureDecorationName(String rawName) {
        if (rawName == null) return false;
        Boolean cached = STRUCTURE_DECO_CACHE.get(rawName);
        if (cached != null) return cached;
        String name = rawName.toUpperCase(Locale.ROOT);
        boolean match = name.contains("MANSION")
                || name.contains("MONUMENT")
                || name.contains("TARGET_X")
                || name.contains("RED_X")
                || name.contains("TRIAL_CHAMBERS")
                || name.contains("VILLAGE")
                || name.contains("JUNGLE_TEMPLE")
                || name.contains("SWAMP_HUT")
                || name.contains("ABANDONED_CAMP")
                || name.contains("ANCIENT_CITY")
                || name.contains("DESERT_PYRAMID")
                || name.contains("MINESHAFT")
                || name.contains("OCEAN_RUIN")
                || name.contains("FORTRESS")
                || name.contains("BASTION")
                || name.contains("STRONGHOLD")
                || name.contains("IGLOO")
                || name.contains("SHIPWRECK")
                || name.contains("TRAIL_RUINS")
                || name.contains("BURIED_TREASURE");
        if (STRUCTURE_DECO_CACHE.size() < MAX_DECO_CACHE_SIZE) {
            STRUCTURE_DECO_CACHE.putIfAbsent(rawName, match);
        }
        return match;
    }

    public static byte fakeCoordinate(long sessionSalt, int mapId, String typeName,
                                      byte origX, byte origY, boolean axisY) {
        int typeHash = java.util.Objects.hashCode(typeName);
        return (byte) mix64(sessionSalt, mapId, typeHash, origX, origY, axisY);
    }

    public static double fakeWorldCoord(long sessionSalt, int mapId, String typeName,
                                        double origX, double origZ, boolean axisZ) {
        if (!Double.isFinite(origX) || !Double.isFinite(origZ)) {
            return 8.0;
        }
        double clampedX = Math.max(-30_000_000.0, Math.min(30_000_000.0, origX));
        double clampedZ = Math.max(-30_000_000.0, Math.min(30_000_000.0, origZ));
        double origAxis = axisZ ? clampedZ : clampedX;
        long cellOrigin = Math.floorDiv((long) Math.floor(origAxis), 4096L) * 4096L;
        int typeHash = java.util.Objects.hashCode(typeName);
        long h = mix64(sessionSalt, mapId, typeHash,
                (long) Math.floor(clampedX), (long) Math.floor(clampedZ), axisZ);
        int offset = (int) Math.floorMod(h, 4096L);
        double candidate = (double) cellOrigin + (offset & ~15) + 8.0;
        if (Double.compare(candidate, origAxis) == 0) {
            candidate = (offset + 16 < 4096) ? candidate + 16.0 : candidate - 16.0;
        }
        return candidate;
    }

    private static long mix64(long salt, int mapId, int typeHash, long a, long b, boolean axis) {
        long h = salt;
        h = h * 31L + mapId;
        h = h * 31L + typeHash;
        h = h * 31L + a;
        h = h * 31L + b;
        h = h * 31L + (axis ? 0x9E3779B97F4A7C15L : 0xBF58476D1CE4E5B9L);
        h ^= (h >>> 33);
        h *= 0xff51afd7ed558ccdL;
        h ^= (h >>> 33);
        h *= 0xc4ceb9fe1a85ec53L;
        h ^= (h >>> 33);
        return h;
    }
}
