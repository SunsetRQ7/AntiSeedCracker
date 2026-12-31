package me.sunsetrqsv.antiseedcracker.util;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.TypedKey;
import io.papermc.paper.registry.tag.TagKey;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.entity.EnderSignal;
import org.bukkit.entity.Entity;
import org.bukkit.generator.structure.Structure;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * Isolated Paper/Folia API bridge with clean Spigot/CraftBukkit fallbacks.
 * Core plugin and listener classes call into this bridge only behind platform checks so
 * Spigot and CraftBukkit never eagerly link Paper-only classes.
 */
public final class PaperCompatBridge {

    private static final boolean HAS_PAPER_REGISTRY =
            PlatformUtil.classExists("io.papermc.paper.registry.RegistryAccess");
    private static final boolean HAS_DATA_COMPONENTS =
            PlatformUtil.classExists("io.papermc.paper.datacomponent.DataComponentTypes");

    private PaperCompatBridge() {}

    @SuppressWarnings("deprecation")
    public static Registry<Structure> getStructureRegistry() {
        if (HAS_PAPER_REGISTRY) {
            try {
                return PaperRegistryOps.getStructureRegistry();
            } catch (Throwable ignored) { }
        }
        return Registry.STRUCTURE;
    }

    public static List<Structure> resolveStructureTag(Registry<Structure> registry, NamespacedKey nsKey) {
        if (registry == null || nsKey == null || !HAS_PAPER_REGISTRY) {
            return List.of();
        }
        try {
            return PaperRegistryOps.resolveStructureTag(registry, nsKey);
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    @SuppressWarnings("deprecation")
    public static boolean isRegisteredLocateTarget(String kind, String target) {
        if (kind == null || target == null || target.isEmpty()) return false;
        boolean isTag = target.startsWith("#");
        String rawKey = isTag ? target.substring(1) : target;
        NamespacedKey nsKey = NamespacedKey.fromString(rawKey);
        if (nsKey == null) return false;

        if (HAS_PAPER_REGISTRY) {
            try {
                return PaperRegistryOps.isRegisteredLocateTarget(kind, isTag, nsKey);
            } catch (Throwable ignored) { }
        }

        // Spigot/CraftBukkit fallback: check standard Bukkit registries for non-tag targets.
        if (isTag) return true;
        return switch (kind) {
            case "structure" -> Registry.STRUCTURE.get(nsKey) != null;
            case "biome" -> Registry.BIOME.get(nsKey) != null;
            case "poi" -> true;
            default -> false;
        };
    }

    @SuppressWarnings("deprecation")
    public static boolean hasMapDecorations(ItemStack stack) {
        if (stack == null) return false;
        if (HAS_DATA_COMPONENTS) {
            try {
                if (PaperDataComponentOps.hasMapDecorations(stack)) {
                    return true;
                }
            } catch (Throwable ignored) { }
        }
        if (stack.getItemMeta() instanceof MapMeta meta) {
            return meta.hasLocationName() || meta.hasColor() || meta.hasMapView();
        }
        return false;
    }

    public static void setEyeTargetPreservingVanilla(EnderSignal eye, Location target) {
        if (eye == null || target == null) return;
        if (PlatformUtil.IS_PAPER) {
            try {
                // Paper 2-arg overload (update=false) preserves vanilla shatter probability and despawn timer.
                eye.setTargetLocation(target, false);
                return;
            } catch (NoSuchMethodError ignored) { }
        }
        eye.setTargetLocation(target);
    }

    public static void teleportAsync(Entity entity, Location target) {
        if (entity == null || target == null) return;
        if (PlatformUtil.IS_PAPER) {
            try {
                entity.teleportAsync(target);
                return;
            } catch (NoSuchMethodError ignored) { }
        }
        entity.teleport(target);
    }

    public static String getWorldKeyString(World world) {
        if (world == null) return "";
        try {
            NamespacedKey key = world.getKey();
            if (key != null) return key.asString();
        } catch (Throwable ignored) { }
        return world.getName() != null ? world.getName() : "";
    }

    public static String getPaperPluginVersion(org.bukkit.plugin.Plugin plugin) {
        if (plugin == null) return null;
        try {
            return plugin.getPluginMeta().getVersion();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean isOwnedByCurrentRegion(World world, int chunkX, int chunkZ) {
        if (!PlatformUtil.IS_FOLIA) return true;
        try {
            return Bukkit.isOwnedByCurrentRegion(world, chunkX, chunkZ);
        } catch (NoSuchMethodError ignored) {
            return true;
        }
    }

    public static boolean isOwnedByCurrentRegion(Location location) {
        if (!PlatformUtil.IS_FOLIA || location == null) return true;
        try {
            return Bukkit.isOwnedByCurrentRegion(location);
        } catch (NoSuchMethodError ignored) {
            return true;
        }
    }

    private static final class PaperRegistryOps {
        private static Registry<Structure> getStructureRegistry() {
            return RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE);
        }

        private static List<Structure> resolveStructureTag(Registry<Structure> registry, NamespacedKey nsKey) {
            List<Structure> out = new ArrayList<>();
            TagKey<Structure> tagKey = TagKey.create(RegistryKey.STRUCTURE, nsKey);
            if (registry.hasTag(tagKey)) {
                for (TypedKey<Structure> member : registry.getTag(tagKey)) {
                    Structure resolved = registry.get(member.key());
                    if (resolved != null) out.add(resolved);
                }
            }
            return out;
        }

        private static boolean isRegisteredLocateTarget(String kind, boolean isTag, NamespacedKey nsKey) {
            if (isTag) {
                return switch (kind) {
                    case "structure" -> RegistryAccess.registryAccess()
                            .getRegistry(RegistryKey.STRUCTURE)
                            .hasTag(TagKey.create(RegistryKey.STRUCTURE, nsKey));
                    case "biome" -> RegistryAccess.registryAccess()
                            .getRegistry(RegistryKey.BIOME)
                            .hasTag(TagKey.create(RegistryKey.BIOME, nsKey));
                    case "poi" -> RegistryAccess.registryAccess()
                            .getRegistry(RegistryKey.POINT_OF_INTEREST_TYPE)
                            .hasTag(TagKey.create(RegistryKey.POINT_OF_INTEREST_TYPE, nsKey));
                    default -> false;
                };
            }
            return switch (kind) {
                case "structure" -> RegistryAccess.registryAccess()
                        .getRegistry(RegistryKey.STRUCTURE).get(nsKey) != null;
                case "biome" -> RegistryAccess.registryAccess()
                        .getRegistry(RegistryKey.BIOME).get(nsKey) != null;
                case "poi" -> RegistryAccess.registryAccess()
                        .getRegistry(RegistryKey.POINT_OF_INTEREST_TYPE).get(nsKey) != null;
                default -> false;
            };
        }
    }

    private static final class PaperDataComponentOps {
        private static boolean hasMapDecorations(ItemStack stack) {
            return stack.hasData(DataComponentTypes.MAP_DECORATIONS);
        }
    }
}
