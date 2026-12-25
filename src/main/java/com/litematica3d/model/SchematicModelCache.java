package com.litematica3d.model;

import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.litematica.schematic.SchematicMetadata;
import fi.dy.masa.litematica.schematic.container.LitematicaBlockStateContainer;
import fi.dy.masa.litematica.selection.Box;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HoneyBlock;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds and caches an occlusion-culled 3D block list for a {@link LitematicaSchematic}
 * so that interactive 3D rendering in the GUI stays fast even for large builds.
 */
public final class SchematicModelCache {
    private static final int[] NO_TINTS = new int[0];
    private static final int MAX_RENDERED_BLOCKS = 45_000;

    public record RenderedBlock(
            float x,
            float y,
            float z,
            int relativeY,
            List<BlockStateModelPart> parts,
            int[] tints,
            boolean translucent
    ) {}

    public record CachedSchematic(
            String name,
            String author,
            int sizeX,
            int sizeY,
            int sizeZ,
            int totalNonAirBlocks,
            int renderedBlockCount,
            int subregionCount,
            float centerX,
            float centerY,
            float centerZ,
            float boundingRadius,
            List<RenderedBlock> opaqueBlocks,
            List<RenderedBlock> translucentBlocks
    ) {}

    private record StateVisual(List<BlockStateModelPart> parts, int[] tints, boolean translucent) {}

    private SchematicModelCache() {}

    public static CachedSchematic build(LitematicaSchematic schematic, String fallbackName) {
        Minecraft mc = Minecraft.getInstance();
        BlockStateModelSet modelSet = mc.getModelManager().getBlockStateModelSet();
        BlockColors blockColors = mc.getBlockColors();
        RandomSource random = RandomSource.create(42L);
        Map<BlockState, StateVisual> visualCache = new HashMap<>();

        List<RenderedBlock> opaque = new ArrayList<>();
        List<RenderedBlock> translucent = new ArrayList<>();

        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        int totalNonAir = 0;

        Map<String, Box> areas = schematic.getAreas();
        for (String regionName : areas.keySet()) {
            LitematicaBlockStateContainer container = schematic.getSubRegionContainer(regionName);
            BlockPos regionPos = schematic.getSubRegionPosition(regionName);
            if (container == null || regionPos == null) {
                continue;
            }

            Vec3i size = container.getSize();
            int sx = size.getX();
            int sy = size.getY();
            int sz = size.getZ();
            int ox = regionPos.getX();
            int oy = regionPos.getY();
            int oz = regionPos.getZ();

            for (int y = 0; y < sy; y++) {
                for (int z = 0; z < sz; z++) {
                    for (int x = 0; x < sx; x++) {
                        BlockState state = container.get(x, y, z);
                        if (state.isAir()) {
                            continue;
                        }
                        totalNonAir++;

                        int wx = ox + x;
                        int wy = oy + y;
                        int wz = oz + z;

                        if (wx < minX) minX = wx;
                        if (wy < minY) minY = wy;
                        if (wz < minZ) minZ = wz;
                        if (wx > maxX) maxX = wx;
                        if (wy > maxY) maxY = wy;
                        if (wz > maxZ) maxZ = wz;

                        if (isFullyOccluded(container, x, y, z, sx, sy, sz)) {
                            continue;
                        }

                        if (opaque.size() + translucent.size() >= MAX_RENDERED_BLOCKS) {
                            continue;
                        }

                        StateVisual visual = visualCache.computeIfAbsent(state, s -> resolveVisual(s, modelSet, blockColors, random));
                        if (visual.parts().isEmpty()) {
                            continue;
                        }

                        RenderedBlock rb = new RenderedBlock(wx, wy, wz, wy, visual.parts(), visual.tints(), visual.translucent());
                        if (visual.translucent()) {
                            translucent.add(rb);
                        } else {
                            opaque.add(rb);
                        }
                    }
                }
            }
        }

        if (minX == Integer.MAX_VALUE) {
            minX = minY = minZ = 0;
            maxX = maxY = maxZ = 0;
        }

        // Normalize relativeY so the bottom-most block is layer 0
        int baseY = minY;
        List<RenderedBlock> normalizedOpaque = new ArrayList<>(opaque.size());
        for (RenderedBlock rb : opaque) {
            normalizedOpaque.add(new RenderedBlock(rb.x(), rb.y(), rb.z(), (int) rb.y() - baseY, rb.parts(), rb.tints(), false));
        }
        List<RenderedBlock> normalizedTranslucent = new ArrayList<>(translucent.size());
        for (RenderedBlock rb : translucent) {
            normalizedTranslucent.add(new RenderedBlock(rb.x(), rb.y(), rb.z(), (int) rb.y() - baseY, rb.parts(), rb.tints(), true));
        }

        int sizeX = (maxX - minX) + 1;
        int sizeY = (maxY - minY) + 1;
        int sizeZ = (maxZ - minZ) + 1;
        float cx = (minX + maxX + 1) * 0.5f;
        float cy = (minY + maxY + 1) * 0.5f;
        float cz = (minZ + maxZ + 1) * 0.5f;
        float radius = (float) Math.sqrt(sizeX * sizeX + sizeY * sizeY + sizeZ * sizeZ) * 0.5f;
        if (radius < 1.0f) {
            radius = 1.0f;
        }

        SchematicMetadata meta = schematic.getMetadata();
        String name = (meta != null && meta.getName() != null && !meta.getName().isBlank()) ? meta.getName() : fallbackName;
        String author = (meta != null && meta.getAuthor() != null && !meta.getAuthor().isBlank()) ? meta.getAuthor() : "—";

        return new CachedSchematic(
                name,
                author,
                sizeX,
                sizeY,
                sizeZ,
                totalNonAir,
                normalizedOpaque.size() + normalizedTranslucent.size(),
                areas.size(),
                cx,
                cy,
                cz,
                radius,
                normalizedOpaque,
                normalizedTranslucent
        );
    }

    private static boolean isFullyOccluded(
            LitematicaBlockStateContainer container,
            int x, int y, int z,
            int sx, int sy, int sz
    ) {
        if (x <= 0 || x >= sx - 1 || y <= 0 || y >= sy - 1 || z <= 0 || z >= sz - 1) {
            return false;
        }
        return isOccluding(container.get(x + 1, y, z))
                && isOccluding(container.get(x - 1, y, z))
                && isOccluding(container.get(x, y + 1, z))
                && isOccluding(container.get(x, y - 1, z))
                && isOccluding(container.get(x, y, z + 1))
                && isOccluding(container.get(x, y, z - 1));
    }

    private static boolean isOccluding(BlockState state) {
        return !state.isAir() && state.canOcclude();
    }

    private static StateVisual resolveVisual(
            BlockState state,
            BlockStateModelSet modelSet,
            BlockColors blockColors,
            RandomSource random
    ) {
        BlockStateModel model = modelSet.get(state);
        List<BlockStateModelPart> parts = new ArrayList<>();
        random.setSeed(42L);
        model.collectParts(random, parts);

        List<BlockTintSource> tintSources = blockColors.getTintSources(state);
        int[] tints;
        if (tintSources.isEmpty()) {
            tints = NO_TINTS;
        } else {
            tints = new int[tintSources.size()];
            for (int i = 0; i < tintSources.size(); i++) {
                tints[i] = tintSources.get(i).color(state);
            }
        }

        Block block = state.getBlock();
        boolean translucent = block instanceof StainedGlassBlock
                || block instanceof StainedGlassPaneBlock
                || block instanceof IceBlock
                || block instanceof SlimeBlock
                || block instanceof HoneyBlock
                || !state.getFluidState().isEmpty();

        return new StateVisual(List.copyOf(parts), tints, translucent);
    }
}
