package dev.cerdavia.sableserverguard.aviation;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.LevelPoseProviderExtension;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * Resolves Simulated laser raycast endpoints from Sable SubLevel plot space into
 * main-world (Overworld/dimension) coordinates using the exact pose semantics of
 * Sable's BlockGetterMixin#clip so ChunkRayClamper validates real world chunks.
 */
public final class SableLaserRayHelper {
    private SableLaserRayHelper() {}

    public record WorldRay(Vec3 from, Vec3 to) {}

    /**
     * Projects {@code [from, to]} into main-world coordinates if either endpoint lies
     * inside a Sable SubLevel plot.
     *
     * <p>Returns {@code null} (zero allocation) when neither endpoint belongs to a
     * Sable SubLevel.
     */
    public static WorldRay resolveToWorldSpace(ServerLevel level, Vec3 from, Vec3 to) {
        SubLevel fromSub = Sable.HELPER.getContaining(level, from);
        SubLevel toSub = Sable.HELPER.getContaining(level, to);
        if (fromSub == null && toSub == null) {
            return null;
        }

        Vec3 worldFrom = from;
        Vec3 worldTo = to;

        if (fromSub != null) {
            Pose3dc fromPose = poseFor(level, fromSub);
            worldFrom = transform(fromPose, from);
            if (toSub != null && toSub != fromSub) {
                worldTo = transform(poseFor(level, toSub), to);
            } else {
                // Covers both toSub == fromSub AND toSub == null (ray stepping past plot edge):
                // always project `to` with `fromSub`'s pose so `to` can never remain at 20M+ plot coords.
                worldTo = transform(fromPose, to);
            }
        } else {
            worldTo = transform(poseFor(level, toSub), to);
        }

        return new WorldRay(worldFrom, worldTo);
    }

    private static Pose3dc poseFor(ServerLevel level, SubLevel sub) {
        if (level instanceof LevelPoseProviderExtension ext) {
            Pose3dc extPose = ext.sable$getPose(sub);
            if (extPose != null) {
                return extPose;
            }
        }
        return sub.logicalPose();
    }

    private static Vec3 transform(Pose3dc pose, Vec3 point) {
        return JOMLConversion.toMojang(pose.transformPosition(JOMLConversion.toJOML(point)));
    }
}
