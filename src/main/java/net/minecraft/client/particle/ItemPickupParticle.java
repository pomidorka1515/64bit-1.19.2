package net.minecraft.client.particle;

import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class ItemPickupParticle extends Particle {
    private static final int LIFE_TIME = 3;
    private final RenderBuffers renderBuffers;
    private final Entity itemEntity;
    private final Entity target;
    private final SectorVec3.Offset renderPosition = new SectorVec3.Offset();
    private int life;
    private final EntityRenderDispatcher entityRenderDispatcher;

    public static ItemPickupParticle create(EntityRenderDispatcher dispatcher, RenderBuffers renderBuffers, ClientLevel level, Entity item, Entity target) {
        SectorVec3 position = exactPosition(item);
        SectorVec3 previous = Particle.pushSpawnPosition(position);
        try {
            return new ItemPickupParticle(dispatcher, renderBuffers, level, item, target, item.getDeltaMovement());
        } finally {
            Particle.restoreSpawnPosition(previous);
        }
    }

    private static SectorVec3 exactPosition(Entity entity) {
        return entity.sectorPosition();
    }

    private static SectorVec3 oldExactPosition(Entity entity) {
        return entity.oldExactPosition();
    }

    private ItemPickupParticle(EntityRenderDispatcher pEntityRenderDispatcher, RenderBuffers pBuffers, ClientLevel pLevel, Entity pItemEntity, Entity pTarget, Vec3 pSpeedVector) {
        super(pLevel, 0.0D, pItemEntity.getY(), 0.0D, pSpeedVector.x, pSpeedVector.y, pSpeedVector.z);
        this.renderBuffers = pBuffers;
        this.itemEntity = this.getSafeCopy(pItemEntity);
        this.target = pTarget;
        this.entityRenderDispatcher = pEntityRenderDispatcher;
    }

    private Entity getSafeCopy(Entity pEntity) {
        return (Entity) (!(pEntity instanceof ItemEntity) ? pEntity : ((ItemEntity) pEntity).copy());
    }

    public ParticleRenderType getRenderType() {
        return ParticleRenderType.CUSTOM;
    }

    public void render(VertexConsumer pBuffer, Camera pRenderInfo, float pPartialTicks) {
        float f = ((float) this.life + pPartialTicks) / 3.0F;
        f *= f;
        SectorVec3 targetCurrent = exactPosition(this.target);
        SectorVec3 targetOld = oldExactPosition(this.target);
        double targetY = (targetCurrent.y() + this.target.getEyeY()) / 2.0D;
        SectorVec3.Offset position = this.renderPosition;
        position.set(targetOld, targetCurrent.relativeX(targetOld) * pPartialTicks, (targetY - targetOld.y()) * pPartialTicks, targetCurrent.relativeZ(targetOld) * pPartialTicks);
        SectorVec3 item = this.exactPosition();
        position.set(item, position.relativeX(item) * f, (position.y() - item.y()) * f, position.relativeZ(item) * f);
        SectorVec3 camera = pRenderInfo.exactPosition();
        try (ParticleRenderPose pose = ParticleRenderPose.acquire()) {
            MultiBufferSource.BufferSource buffers = this.renderBuffers.bufferSource();
            this.entityRenderDispatcher.render(
                    this.itemEntity, position.relativeX(camera), position.y() - camera.y(), position.relativeZ(camera),
                    this.itemEntity.getYRot(), pPartialTicks, pose, buffers, this.entityRenderDispatcher.getPackedLightCoords(this.itemEntity, pPartialTicks));
            buffers.endBatch();
        }
    }

    public void tick() {
        ++this.life;
        if (this.life == 3) {
            this.remove();
        }
    }
}
