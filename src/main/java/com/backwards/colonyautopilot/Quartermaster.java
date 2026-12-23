// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.ItemStackUtils;
import com.minecolonies.core.colony.buildings.AbstractBuildingGuards;
import com.minecolonies.core.colony.buildings.AbstractBuildingStructureBuilder;
import com.minecolonies.core.colony.buildings.utils.BuildingBuilderResource;
import com.minecolonies.core.colony.jobs.AbstractJobGuard;
import com.minecolonies.core.colony.jobs.JobBlacksmith;
import com.minecolonies.core.colony.jobs.JobCombatTraining;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.jobs.JobUndertaker;
import com.minecolonies.core.colony.jobs.guard.JobHuscarl;
import com.minecolonies.core.colony.jobs.guard.JobKnight;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class Quartermaster
{
    private static final int PERIOD_TICKS = 200;

    // 26.1: tools are plain Items with components, so the kind of a tool is its item tag instead of its class.
    private static final Map<net.minecraft.tags.TagKey<Item>, Item[]> TOOLS = Map.of(
      net.minecraft.tags.ItemTags.PICKAXES, new Item[] {Items.STONE_PICKAXE, Items.IRON_PICKAXE, Items.DIAMOND_PICKAXE},
      net.minecraft.tags.ItemTags.AXES, new Item[] {Items.STONE_AXE, Items.IRON_AXE, Items.DIAMOND_AXE},
      net.minecraft.tags.ItemTags.SHOVELS, new Item[] {Items.STONE_SHOVEL, Items.IRON_SHOVEL, Items.DIAMOND_SHOVEL},
      net.minecraft.tags.ItemTags.HOES, new Item[] {Items.STONE_HOE, Items.IRON_HOE, Items.DIAMOND_HOE},
      net.minecraft.tags.ItemTags.SWORDS, new Item[] {Items.STONE_SWORD, Items.IRON_SWORD, Items.DIAMOND_SWORD});

    /**
     * @return the tool kind (item tag) of a stack, or null if it is not one of the upgradable tools.
     */
    private static net.minecraft.tags.TagKey<Item> kindOf(final ItemStack stack)
    {
        if (stack.isEmpty())
        {
            return null;
        }
        for (final net.minecraft.tags.TagKey<Item> kind : TOOLS.keySet())
        {
            if (stack.is(kind))
            {
                return kind;
            }
        }
        return null;
    }

    /**
     * 26.1: vanilla tool and armor materials are no longer objects on the item; the material of a vanilla item is
     * the first word of its id (wooden, stone, iron, golden, diamond, netherite, leather, chainmail).
     */
    static String vanillaMaterial(final Item item)
    {
        final net.minecraft.resources.Identifier id = BuiltInRegistries.ITEM.getKey(item);
        if (!id.getNamespace().equals("minecraft") || !id.getPath().contains("_"))
        {
            return "";
        }
        return id.getPath().substring(0, id.getPath().indexOf('_'));
    }

    private static final Map<EquipmentSlot, Item[]> ARMOR = Map.of(
      EquipmentSlot.HEAD, new Item[] {Items.GOLDEN_HELMET, Items.CHAINMAIL_HELMET, Items.IRON_HELMET, Items.DIAMOND_HELMET},
      EquipmentSlot.CHEST, new Item[] {Items.GOLDEN_CHESTPLATE, Items.CHAINMAIL_CHESTPLATE, Items.IRON_CHESTPLATE, Items.DIAMOND_CHESTPLATE},
      EquipmentSlot.LEGS, new Item[] {Items.GOLDEN_LEGGINGS, Items.CHAINMAIL_LEGGINGS, Items.IRON_LEGGINGS, Items.DIAMOND_LEGGINGS},
      EquipmentSlot.FEET, new Item[] {Items.GOLDEN_BOOTS, Items.CHAINMAIL_BOOTS, Items.IRON_BOOTS, Items.DIAMOND_BOOTS});

    private int tickCounter = 28;

    @SubscribeEvent
    public void onServerTick(final ServerTickEvent.Post event)
    {
        if (!AutopilotConfig.masterOn() || ++tickCounter < PERIOD_TICKS)
        {
            return;
        }
        tickCounter = 0;

        for (final IColony colony : IColonyManager.getInstance().getAllColonies())
        {

            if (!AutopilotConfig.get(colony, AutopilotConfig.PROVIDENCE_ENABLED) || !AutopilotConfig.get(colony, AutopilotConfig.QUARTERMASTER))
            {
                continue;
            }
            try
            {
                outfitColony(colony);
            }
            catch (final Exception e)
            {
                ColonyAutopilot.LOGGER.warn("Quartermaster round failed for colony {}", colony.getName(), e);
            }
        }
    }

    static int smithTier(final IColony colony)
    {
        int smithy = 0;
        for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values())
        {
            if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutBlacksmith)
            {
                smithy = Math.max(smithy, building.getBuildingLevel());
            }
        }
        final IBuilding hall = colony.getServerBuildingManager().getTownHall();
        return smithy == 0 ? 0 : smithy >= 5 && hall != null && hall.getBuildingLevel() >= 5 ? 2 : 1;
    }

    private void outfitColony(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return;
        }
        final int smithTier = smithTier(colony);
        final int colonyToolTier = smithTier + 1;

        final int colonyArmorTier = smithTier == 0 ? 1 : smithTier + 2;

        final boolean progression = AutopilotConfig.progressionMode(colony);
        final boolean tools = AutopilotConfig.get(colony, AutopilotConfig.PROVIDENCE_TOOLS);
        final boolean armour = AutopilotConfig.get(colony, AutopilotConfig.PROVIDENCE_ARMOUR_WEAPONS);

        for (final ICitizenData citizen : colony.getCitizenManager().getCitizens())
        {

            if (citizen.getWorkBuilding() == null || citizen.getJob() instanceof JobDeliveryman || citizen.getJob() instanceof JobBlacksmith
                  || citizen.getJob() instanceof JobUndertaker)
            {
                continue;
            }

            if (tools)
            {

                final Set<Item> materials = new HashSet<>();
                if (citizen.getWorkBuilding() instanceof AbstractBuildingStructureBuilder builder)
                {
                    for (final BuildingBuilderResource resource : builder.getNeededResources().values())
                    {
                        materials.add(resource.getItemStack().getItem());
                    }
                }
                upgradeTools(colony, level, citizen, colonyToolTier, materials, progression);
            }
            if (armour)
            {
                upgradeArmor(colony, level, citizen, colonyArmorTier);
            }
        }
    }

    private static void upgradeTools(final IColony colony, final ServerLevel level, final ICitizenData citizen, final int colonyToolTier,
                                     final Set<Item> materials, final boolean progression)
    {
        final int cap = Math.min(citizen.getWorkBuilding().getMaxEquipmentLevel(), colonyToolTier);
        if (cap < 1)
        {
            return;
        }
        final InventoryCitizen pockets = citizen.getInventory();

        final Set<net.minecraft.tags.TagKey<Item>> kindsAtCap = new HashSet<>();
        for (int slot = 0; progression && slot < pockets.getSlots(); slot++)
        {
            final ItemStack held = pockets.getStackInSlot(slot);
            final net.minecraft.tags.TagKey<Item> heldKind = kindOf(held);
            if (heldKind != null && toolTier(held) >= cap)
            {
                kindsAtCap.add(heldKind);
            }
        }
        for (int slot = 0; slot < pockets.getSlots(); slot++)
        {
            final ItemStack held = pockets.getStackInSlot(slot);
            final int heldTier = toolTier(held);
            final net.minecraft.tags.TagKey<Item> kind = kindOf(held);
            final Item[] ladder = kind == null ? null : TOOLS.get(kind);
            if (ladder == null || heldTier < 0 || heldTier >= cap || kindsAtCap.contains(kind) || materials.contains(held.getItem()))
            {
                continue;
            }
            final ItemStack upgrade = new ItemStack(ladder[cap - 1]);

            if (Treasury.isCurrency(upgrade) || !Treasury.canAfford(colony, level, Treasury.cost(upgrade)))
            {
                return;
            }

            final IJob<?> job = citizen.getJob();
            if (!(job instanceof AbstractJobGuard || citizen.getWorkBuilding() instanceof AbstractBuildingGuards
                    ? job instanceof JobKnight && kind == (job instanceof JobHuscarl ? net.minecraft.tags.ItemTags.AXES : net.minecraft.tags.ItemTags.SWORDS)
                    : job instanceof JobCombatTraining ? kind == net.minecraft.tags.ItemTags.SWORDS
                    : citizen.getWorkBuilding().buildingRequiresCertainAmountOfItem(new ItemStack(held.getItem()), new ArrayList<>(), true, job.getJobRegistryEntry()) == 0))
            {
                continue;
            }
            if (!InventoryUtils.insert(pockets, upgrade.copy()).isEmpty())
            {
                return;
            }

            Treasury.charge(colony, level, Treasury.cost(upgrade), citizen.getJob() instanceof AbstractJobGuard ? Treasury.Line.GEAR : Treasury.Line.TOOLS);
            final ItemStack retired = pockets.extractItem(slot, held.getCount(), false);
            ColonyAutopilot.LOGGER.debug("[{}] the quartermaster upgraded {}'s {} to {}",
              colony.getName(), citizen.getName(), retired.getHoverName().getString(), upgrade.getHoverName().getString());

            if (progression)
            {
                kindsAtCap.add(kind);
            }
        }
    }

    private static void upgradeArmor(final IColony colony, final ServerLevel level, final ICitizenData citizen, final int colonyArmorTier)
    {
        if (!(citizen.getJob() instanceof AbstractJobGuard))
        {
            return;
        }

        final int cap = Math.min(Math.min(citizen.getWorkBuilding().getBuildingLevelEquivalent(), 4), colonyArmorTier);
        if (cap < 1)
        {
            return;
        }
        final InventoryCitizen inventory = citizen.getInventory();
        for (final Map.Entry<EquipmentSlot, Item[]> entry : ARMOR.entrySet())
        {
            final ItemStack worn = inventory.getArmorInSlot(entry.getKey());
            if (worn.isEmpty())
            {
                continue;
            }

            if (!com.minecolonies.api.util.ArmorUtil.isArmor(worn.getItem())
                  || !BuiltInRegistries.ITEM.getKey(worn.getItem()).getNamespace().equals("minecraft"))
            {
                continue;
            }
            final int wornLevel = ItemStackUtils.getArmorLevel(worn);
            if (wornLevel >= cap)
            {
                continue;
            }
            final ItemStack upgrade = new ItemStack(entry.getValue()[cap - 1]);

            if (Treasury.isCurrency(upgrade) || !Treasury.charge(colony, level, Treasury.cost(upgrade), Treasury.Line.GEAR))
            {
                return;
            }

            inventory.forceClearArmorInSlot(entry.getKey(), worn);
            inventory.forceArmorStackToSlot(entry.getKey(), upgrade);
            ColonyAutopilot.LOGGER.debug("[{}] the quartermaster re-armored {}: {} replaces {}",
              colony.getName(), citizen.getName(), upgrade.getHoverName().getString(), worn.getHoverName().getString());
        }
    }

    private static int toolTier(final ItemStack stack)
    {
        if (stack.isEmpty() || kindOf(stack) == null)
        {
            return -1;
        }
        return switch (vanillaMaterial(stack.getItem()))
        {
            case "wooden", "golden" -> 0;
            case "stone" -> 1;
            case "iron" -> 2;
            case "diamond" -> 3;
            case "netherite" -> 4;
            default -> -1;
        };
    }
}
