package dev.nexopvp.movement;

import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.List;

/** Minecraft adapter for {@link PathSearch}. */
public final class Pathfinder {
    private Pathfinder() {}

    public static List<BlockPos> find(ClientWorld w, BlockPos start, BlockPos goal, int maxNodes) {
        return PathSearch.find(new McGrid(w), start, goal, maxNodes);
    }

    private record McGrid(ClientWorld w) implements PathSearch.Grid {
        @Override public boolean passable(BlockPos p) {
            if (w.getFluidState(p).isIn(FluidTags.LAVA)) return false;
            if (MovementController.dangerous(w, p)) return false;
            if (climbable(p)) return true; // ladders have a thin collision box
            return w.getBlockState(p).getCollisionShape(w, p).isEmpty();
        }
        @Override public boolean climbable(BlockPos p) {
            String id = net.minecraft.registry.Registries.BLOCK.getId(w.getBlockState(p).getBlock()).getPath();
            return id.equals("ladder") || id.equals("scaffolding") || id.endsWith("vine") || id.endsWith("vines") || id.endsWith("vines_plant");
        }
        @Override public boolean deadly(BlockPos p) {
            return w.getFluidState(p).isIn(FluidTags.LAVA) || MovementController.dangerous(w, p);
        }
        @Override public boolean water(BlockPos p) { return !w.getFluidState(p).isEmpty(); }
        @Override public boolean solidFloor(BlockPos f) {
            var shape = w.getBlockState(f).getCollisionShape(w, f);
            return !shape.isEmpty() && shape.getMax(Direction.Axis.Y) <= 1.0 && !MovementController.dangerous(w, f);
        }
    }
}
