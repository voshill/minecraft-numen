package com.dwinovo.numen.pathing.drive;

import net.minecraft.world.phys.Vec3;

/** 连续放料必须伴随身体推进;上下移动也算,绕路不要求每一步更接近终点。 */
final class PlacementProgress {
    private Vec3 anchor;
    private int placed;

    boolean observe(Vec3 position, boolean placement) {
        if (anchor == null || anchor.distanceToSqr(position) >= 4) {
            anchor = position;
            placed = 0;
        }
        if (placement) placed++;
        return placed >= 8;
    }
}
