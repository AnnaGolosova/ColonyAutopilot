// Colony Autopilot - Meadowmark port to Minecraft 26.1.2 - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * 26.1: saved data is described by a SavedDataType and its file moves from data/colonyautopilot_&lt;name&gt;.dat to
 * data/colonyautopilot/&lt;name&gt;.dat. The type built here reads the 1.21.1 file once when there is no new file yet.
 */
final class LegacySavedData
{
    private LegacySavedData()
    {
    }

    static <T extends SavedData> SavedDataType<T> type(
      final String path,
      final String legacyName,
      final Supplier<T> create,
      final BiFunction<CompoundTag, HolderLookup.Provider, T> load,
      final SaveFunction<T> save)
    {
        return new SavedDataType<>(
          Identifier.fromNamespaceAndPath(ColonyAutopilot.MOD_ID, path),
          level -> createOrMigrate(level, legacyName, create, load),
          level -> CompoundTag.CODEC.xmap(tag -> load.apply(tag, registries(level)), data -> save.save(data, new CompoundTag(), registries(level))));
    }

    interface SaveFunction<T>
    {
        CompoundTag save(T data, CompoundTag tag, HolderLookup.Provider registries);
    }

    private static HolderLookup.Provider registries(final ServerLevel level)
    {
        return level != null ? level.registryAccess() : RegistryAccess.EMPTY;
    }


    /**
     * 1.21.1 kept the data of the overworld in world/data, of the nether in world/DIM-1/data and of the end in
     * world/DIM1/data; 26.1 moves every dimension to world/dimensions/<namespace>/<path>/data and only moves
     * vanilla's own files there. Mod files stay at the old place, so they are looked up there.
     */
    private static java.nio.file.Path legacyDataFolder(final net.minecraft.server.level.ServerLevel level)
    {
        final java.nio.file.Path root = level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
        if (level.dimension() == net.minecraft.world.level.Level.OVERWORLD)
        {
            return root.resolve("data");
        }
        if (level.dimension() == net.minecraft.world.level.Level.NETHER)
        {
            return root.resolve("DIM-1").resolve("data");
        }
        if (level.dimension() == net.minecraft.world.level.Level.END)
        {
            return root.resolve("DIM1").resolve("data");
        }
        return level.getDataStorage().dataFolder;
    }
    private static <T extends SavedData> T createOrMigrate(
      final ServerLevel level,
      final String legacyName,
      final Supplier<T> create,
      final BiFunction<CompoundTag, HolderLookup.Provider, T> load)
    {
        if (level == null)
        {
            return create.get();
        }
        final Path legacy = legacyDataFolder(level).resolve(legacyName + ".dat");
        if (Files.isRegularFile(legacy))
        {
            try
            {
                final CompoundTag file = NbtIo.readCompressed(legacy, NbtAccounter.unlimitedHeap());
                final T data = load.apply(file.getCompoundOrEmpty("data"), level.registryAccess());
                data.setDirty();
                ColonyAutopilot.LOGGER.info("Migrated Colony Autopilot data {} (1.21.1 layout)", legacy);
                return data;
            }
            catch (final IOException e)
            {
                ColonyAutopilot.LOGGER.error("Could not read the 1.21.1 Colony Autopilot data {}", legacy, e);
            }
        }
        return create.get();
    }
}
