// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.ArrayList;
import java.util.List;

public final class ZoneRenderer
{
    private static List<AABB> cachedBoxes = List.of();
    private static long lastRebuildTick = Long.MIN_VALUE;

    private ZoneRenderer()
    {
    }

    static void register()
    {
        NeoForge.EVENT_BUS.register(ZoneRenderer.class);
    }

    @SubscribeEvent
    public static void onRenderLevel(final RenderLevelStageEvent.AfterTranslucentBlocks event)
    {
        final Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null
              || (!mc.player.getMainHandItem().is(ModItems.ZONE_MARKER.get())
                    && !mc.player.getOffhandItem().is(ModItems.ZONE_MARKER.get())))
        {
            return;
        }

        final long now = mc.level.getGameTime();
        if (now < lastRebuildTick || now >= lastRebuildTick + 20L)
        {
            lastRebuildTick = now;
            cachedBoxes = rebuild(mc);
        }
        if (cachedBoxes.isEmpty())
        {
            return;
        }

        final Camera camera = mc.gameRenderer.getMainCamera();
        // 26.1: the stage is an event subclass; boxes are drawn with ShapeRenderer and the lines render type.
        final Vec3 cam = camera.position();
        final PoseStack pose = event.getPoseStack();
        final MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        final VertexConsumer lines = buffers.getBuffer(net.minecraft.client.renderer.rendertype.RenderTypes.lines());
        final float width = mc.gameRenderer.getGameRenderState().windowRenderState.appropriateLineWidth;
        final int color = net.minecraft.util.ARGB.colorFromFloat(0.85F, 0.15F, 0.9F, 0.35F);
        for (final AABB box : cachedBoxes)
        {
            net.minecraft.client.renderer.ShapeRenderer.renderShape(pose, lines, net.minecraft.world.phys.shapes.Shapes.create(box), -cam.x, -cam.y, -cam.z, color, width);
        }
        buffers.endBatch(net.minecraft.client.renderer.rendertype.RenderTypes.lines());
    }

    private static List<AABB> rebuild(final Minecraft mc)
    {
        if (mc.getSingleplayerServer() == null)
        {
            return List.of();
        }

        final ProtectedZones zones = ProtectedZones.loaded(mc.level.dimension());
        if (zones == null)
        {
            return List.of();
        }
        final List<SiteSelector.Footprint> footprints = zones.allBoxes();
        if (footprints.isEmpty())
        {
            return List.of();
        }
        final List<AABB> boxes = new ArrayList<>(footprints.size());
        for (final SiteSelector.Footprint f : footprints)
        {
            int minH = Integer.MAX_VALUE;
            int maxH = Integer.MIN_VALUE;
            final int[][] corners = {{f.minX(), f.minZ()}, {f.minX(), f.maxZ()}, {f.maxX(), f.minZ()}, {f.maxX(), f.maxZ()}};
            for (final int[] c : corners)
            {
                final int h = mc.level.getHeight(Heightmap.Types.WORLD_SURFACE, c[0], c[1]);
                minH = Math.min(minH, h);
                maxH = Math.max(maxH, h);
            }

            boxes.add(new AABB(f.minX(), minH - 1.0, f.minZ(), f.maxX() + 1.0, maxH + 6.0, f.maxZ() + 1.0));
        }
        return boxes;
    }
}
