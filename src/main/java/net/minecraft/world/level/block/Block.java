package net.minecraft.world.level.block;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.google.common.collect.ImmutableMap;
import com.mojang.logging.LogUtils;

import it.unimi.dsi.fastutil.longs.Long2ByteLinkedOpenHashMap;

import net.minecraft.SharedConstants;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMapper;
import net.minecraft.core.NonNullList;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.Stats;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import org.slf4j.Logger;

import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import javax.annotation.Nullable;

public class Block extends BlockBehaviour implements ItemLike {
    private static final Logger LOGGER = LogUtils.getLogger();
    private final Holder.Reference<Block> builtInRegistryHolder = Registry.BLOCK.createIntrusiveHolder(this);
    public static final IdMapper<BlockState> BLOCK_STATE_REGISTRY = new IdMapper<>();
    private static final LoadingCache<VoxelShape, Boolean> SHAPE_FULL_BLOCK_CACHE =
            CacheBuilder.newBuilder()
                    .maximumSize(512L)
                    .weakKeys()
                    .build(
                            new CacheLoader<VoxelShape, Boolean>() {
                                public Boolean load(VoxelShape p_49972_) {
                                    return !Shapes.joinIsNotEmpty(Shapes.block(), p_49972_, BooleanOp.NOT_SAME);
                                }
                            });
    public static final int UPDATE_NEIGHBORS = 1;
    public static final int UPDATE_CLIENTS = 2;
    public static final int UPDATE_INVISIBLE = 4;
    public static final int UPDATE_IMMEDIATE = 8;
    public static final int UPDATE_KNOWN_SHAPE = 16;
    public static final int UPDATE_SUPPRESS_DROPS = 32;
    public static final int UPDATE_MOVE_BY_PISTON = 64;
    public static final int UPDATE_SUPPRESS_LIGHT = 128;
    public static final int UPDATE_NONE = 4;
    public static final int UPDATE_ALL = 3;
    public static final int UPDATE_ALL_IMMEDIATE = 11;
    public static final float INDESTRUCTIBLE = -1.0F;
    public static final float INSTANT = 0.0F;
    public static final int UPDATE_LIMIT = 512;
    protected final StateDefinition<Block, BlockState> stateDefinition;
    private BlockState defaultBlockState;
    @Nullable private String descriptionId;
    @Nullable private Item item;
    /*
     * The old cache used BlockStatePairKey, which meant that every lookup
     * allocated an object before the map could even determine whether it was a
     * hit. Keep one primitive cache per direction so the direction does not
     * have to be packed into the state-id key. The maps are deliberately
     * non-resizing, like the old cache: this is a hot render path and its
     * bounded LRU must not allocate after initialization.
     */
    private static final int OCCLUSION_CACHE_SIZE = 2048;
    private static final int OCCLUSION_CACHE_SIZE_PER_FACE = (OCCLUSION_CACHE_SIZE + 5) / 6;
    private static final ThreadLocal<LongOcclusionCache> OCCLUSION_CACHE = ThreadLocal.withInitial(LongOcclusionCache::new);

    private static final class LongOcclusionCache {
        private final Long2ByteLinkedOpenHashMap[] byFace = new Long2ByteLinkedOpenHashMap[6];

        private LongOcclusionCache() {
            for (int i = 0; i < this.byFace.length; ++i) {
                this.byFace[i] =
                        new Long2ByteLinkedOpenHashMap(OCCLUSION_CACHE_SIZE_PER_FACE, 0.25F) {
                            protected void rehash(int p_49979_) {}
                        };
                this.byFace[i].defaultReturnValue((byte) 127);
            }
        }
    }

    public static int getId(@Nullable BlockState pState) {
        if (pState == null) {
            return 0;
        } else {
            int i = BLOCK_STATE_REGISTRY.getId(pState);
            return i == -1 ? 0 : i;
        }
    }

    public static BlockState stateById(int pId) {
        BlockState blockstate = BLOCK_STATE_REGISTRY.byId(pId);
        return blockstate == null ? Blocks.AIR.defaultBlockState() : blockstate;
    }

    public static Block byItem(@Nullable Item pItem) {
        return pItem instanceof BlockItem ? ((BlockItem) pItem).getBlock() : Blocks.AIR;
    }

    public static BlockState pushEntitiesUp(BlockState pOldState, BlockState pNewState, LevelAccessor pLevel, BlockPos pPos) {
        VoxelShape voxelshape = Shapes.joinUnoptimized(pOldState.getCollisionShape(pLevel, pPos), pNewState.getCollisionShape(pLevel, pPos), BooleanOp.ONLY_SECOND);
        if (voxelshape.isEmpty()) {
            return pNewState;
        } else {
            // Keep the new collision volume in the block's local frame. Absolute
            // doubles can lose entire blocks here, including the teleport's X/Z.
            net.minecraft.world.phys.SectorPhysicsOrigin origin = new net.minecraft.world.phys.SectorPhysicsOrigin(pPos.getX(), pPos.getY(), pPos.getZ());
            net.minecraft.world.phys.AABB bounds = voxelshape.bounds();
            net.minecraft.world.phys.SectorAABB exactBounds =
                    new net.minecraft.world.phys.SectorAABB(pPos.getX(), bounds.minX, (double) pPos.getY() + bounds.minY, pPos.getZ(), bounds.minZ, pPos.getX(), bounds.maxX, (double) pPos.getY() + bounds.maxY, pPos.getZ(), bounds.maxZ);
            for (Entity entity : pLevel.getSectorEntities(null, exactBounds, bounds, origin, net.minecraft.world.entity.EntitySelector.NO_SPECTATORS)) {
                double d0 = Shapes.collide(Direction.Axis.Y, entity.getSectorBoundingBox().toLocalAABB(origin).move(0.0D, 1.0D, 0.0D), List.of(voxelshape), -1.0D);
                entity.teleportTo(entity.sectorPosition().add(0.0D, 1.0D + d0, 0.0D));
            }

            return pNewState;
        }
    }

    public static VoxelShape box(double pX1, double pY1, double pZ1, double pX2, double pY2, double pZ2) {
        return Shapes.box(pX1 / 16.0D, pY1 / 16.0D, pZ1 / 16.0D, pX2 / 16.0D, pY2 / 16.0D, pZ2 / 16.0D);
    }

    public static BlockState updateFromNeighbourShapes(BlockState pCurrentState, LevelAccessor pLevel, BlockPos pPos) {
        BlockState blockstate = pCurrentState;
        BlockPos.MutableBlockPos blockpos$mutableblockpos = new BlockPos.MutableBlockPos();

        for (Direction direction : UPDATE_SHAPE_ORDER) {
            blockpos$mutableblockpos.setWithOffset(pPos, direction);
            blockstate = blockstate.updateShape(direction, pLevel.getBlockState(blockpos$mutableblockpos), pLevel, pPos, blockpos$mutableblockpos);
        }

        return blockstate;
    }

    public static void updateOrDestroy(BlockState pOldState, BlockState pNewState, LevelAccessor pLevel, BlockPos pPos, int pFlags) {
        updateOrDestroy(pOldState, pNewState, pLevel, pPos, pFlags, 512);
    }

    public static void updateOrDestroy(BlockState pOldState, BlockState pNewState, LevelAccessor pLevel, BlockPos pPos, int pFlags, int pRecursionLeft) {
        if (pNewState != pOldState) {
            if (pNewState.isAir()) {
                if (!pLevel.isClientSide()) {
                    pLevel.destroyBlock(pPos, (pFlags & 32) == 0, (Entity) null, pRecursionLeft);
                }
            } else {
                pLevel.setBlock(pPos, pNewState, pFlags & -33, pRecursionLeft);
            }
        }
    }

    public Block(BlockBehaviour.Properties pProperties) {
        super(pProperties);
        StateDefinition.Builder<Block, BlockState> builder = new StateDefinition.Builder<>(this);
        this.createBlockStateDefinition(builder);
        this.stateDefinition = builder.create(Block::defaultBlockState, BlockState::new);
        this.registerDefaultState(this.stateDefinition.any());
        if (SharedConstants.IS_RUNNING_IN_IDE) {
            String s = this.getClass().getSimpleName();
            if (!s.endsWith("Block")) {
                LOGGER.error("Block classes should end with Block and {} doesn't.", (Object) s);
            }
        }
    }

    public static boolean isExceptionForConnection(BlockState pState) {
        return pState.getBlock() instanceof LeavesBlock
                || pState.is(Blocks.BARRIER)
                || pState.is(Blocks.CARVED_PUMPKIN)
                || pState.is(Blocks.JACK_O_LANTERN)
                || pState.is(Blocks.MELON)
                || pState.is(Blocks.PUMPKIN)
                || pState.is(BlockTags.SHULKER_BOXES);
    }

    public boolean isRandomlyTicking(BlockState pState) {
        return this.isRandomlyTicking;
    }

    public static boolean shouldRenderFace(BlockState pState, BlockGetter pLevel, BlockPos pOffset, Direction pFace, BlockPos pPos) {
        // Neighbor positions saturate at the Int1088 limits. Such a neighbor is
        // actually void, not the boundary block itself.
        if (isWorldBoundaryFace(pOffset, pFace)) {
            return true;
        }
        BlockState blockstate = pLevel.getBlockState(pPos);
        if (pState.skipRendering(blockstate, pFace)) {
            return false;
        } else if (blockstate.canOcclude()) {
            // Block states are registered before rendering starts, so their
            // integer ids are stable and let this lookup avoid a temporary key.
            long key = ((long) BLOCK_STATE_REGISTRY.getId(pState) << 32) | (BLOCK_STATE_REGISTRY.getId(blockstate) & 0xffffffffL);
            Long2ByteLinkedOpenHashMap cache = OCCLUSION_CACHE.get().byFace[pFace.ordinal()];
            byte b0 = cache.getAndMoveToFirst(key);
            if (b0 != 127) {
                return b0 != 0;
            } else {
                VoxelShape voxelshape = pState.getFaceOcclusionShape(pLevel, pOffset, pFace);
                if (voxelshape.isEmpty()) {
                    return true;
                } else {
                    VoxelShape voxelshape1 = blockstate.getFaceOcclusionShape(pLevel, pPos, pFace.getOpposite());
                    boolean flag = Shapes.joinIsNotEmpty(voxelshape, voxelshape1, BooleanOp.ONLY_FIRST);
                    if (cache.size() == OCCLUSION_CACHE_SIZE_PER_FACE) {
                        cache.removeLastByte();
                    }

                    cache.putAndMoveToFirst(key, (byte) (flag ? 1 : 0));
                    return flag;
                }
            }
        } else {
            return true;
        }
    }

    private static boolean isWorldBoundaryFace(BlockPos pos, Direction face) {
        boolean x = face == Direction.WEST || face == Direction.EAST;
        if (!x && face != Direction.NORTH && face != Direction.SOUTH) return false;
        boolean minimum = face == Direction.WEST || face == Direction.NORTH;
        // Reject ordinary positions before inspecting the remaining limbs. In
        // particular, do not materialize an Int1088 from a mutable render cursor.
        long low = x ? pos.xLimb(0) : pos.zLimb(0);
        if (low != (minimum ? 0L : -1L)) return false;
        for (int i = 1; i < 16; ++i) {
            if ((x ? pos.xLimb(i) : pos.zLimb(i)) != (minimum ? 0L : -1L)) return false;
        }
        return (x ? pos.xLimb(16) : pos.zLimb(16)) == (minimum ? net.minecraft.core.Int1088.MIN.limb(16) : net.minecraft.core.Int1088.MAX.limb(16));
    }

    public static boolean canSupportRigidBlock(BlockGetter pLevel, BlockPos pPos) {
        return pLevel.getBlockState(pPos).isFaceSturdy(pLevel, pPos, Direction.UP, SupportType.RIGID);
    }

    public static boolean canSupportCenter(LevelReader pLevel, BlockPos pPos, Direction pDirection) {
        BlockState blockstate = pLevel.getBlockState(pPos);
        return pDirection == Direction.DOWN && blockstate.is(BlockTags.UNSTABLE_BOTTOM_CENTER) ? false : blockstate.isFaceSturdy(pLevel, pPos, pDirection, SupportType.CENTER);
    }

    public static boolean isFaceFull(VoxelShape pShape, Direction pFace) {
        VoxelShape voxelshape = pShape.getFaceShape(pFace);
        return isShapeFullBlock(voxelshape);
    }

    public static boolean isShapeFullBlock(VoxelShape pShape) {
        return SHAPE_FULL_BLOCK_CACHE.getUnchecked(pShape);
    }

    public boolean propagatesSkylightDown(BlockState pState, BlockGetter pLevel, BlockPos pPos) {
        return !isShapeFullBlock(pState.getShape(pLevel, pPos)) && pState.getFluidState().isEmpty();
    }

    public void animateTick(BlockState pState, Level pLevel, BlockPos pPos, RandomSource pRandom) {}

    public void destroy(LevelAccessor pLevel, BlockPos pPos, BlockState pState) {}

    public static List<ItemStack> getDrops(BlockState pState, ServerLevel pLevel, BlockPos pPos, @Nullable BlockEntity pBlockEntity) {
        LootContext.Builder lootcontext$builder =
                (new LootContext.Builder(pLevel))
                        .withRandom(pLevel.random)
                        .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pPos))
                        .withParameter(LootContextParams.TOOL, ItemStack.EMPTY)
                        .withOptionalParameter(LootContextParams.BLOCK_ENTITY, pBlockEntity);
        return pState.getDrops(lootcontext$builder);
    }

    public static List<ItemStack> getDrops(BlockState pState, ServerLevel pLevel, BlockPos pPos, @Nullable BlockEntity pBlockEntity, @Nullable Entity pEntity, ItemStack pTool) {
        LootContext.Builder lootcontext$builder =
                (new LootContext.Builder(pLevel))
                        .withRandom(pLevel.random)
                        .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pPos))
                        .withParameter(LootContextParams.TOOL, pTool)
                        .withOptionalParameter(LootContextParams.THIS_ENTITY, pEntity)
                        .withOptionalParameter(LootContextParams.BLOCK_ENTITY, pBlockEntity);
        return pState.getDrops(lootcontext$builder);
    }

    public static void dropResources(BlockState pState, LootContext.Builder pLootContextBuilder) {
        ServerLevel serverlevel = pLootContextBuilder.getLevel();
        BlockPos blockpos = new BlockPos(pLootContextBuilder.getParameter(LootContextParams.ORIGIN));
        pState.getDrops(pLootContextBuilder)
                .forEach(p_152406_ -> {
                    popResource(serverlevel, blockpos, p_152406_);
                });
        pState.spawnAfterBreak(serverlevel, blockpos, ItemStack.EMPTY, true);
    }

    public static void dropResources(BlockState pState, Level pLevel, BlockPos pPos) {
        if (pLevel instanceof ServerLevel) {
            getDrops(pState, (ServerLevel) pLevel, pPos, (BlockEntity) null)
                    .forEach(p_49944_ -> {
                        popResource(pLevel, pPos, p_49944_);
                    });
            pState.spawnAfterBreak((ServerLevel) pLevel, pPos, ItemStack.EMPTY, true);
        }
    }

    public static void dropResources(BlockState pState, LevelAccessor pLevel, BlockPos pPos, @Nullable BlockEntity pBlockEntity) {
        if (pLevel instanceof ServerLevel) {
            getDrops(pState, (ServerLevel) pLevel, pPos, pBlockEntity)
                    .forEach(p_49859_ -> {
                        popResource((ServerLevel) pLevel, pPos, p_49859_);
                    });
            pState.spawnAfterBreak((ServerLevel) pLevel, pPos, ItemStack.EMPTY, true);
        }
    }

    public static void dropResources(BlockState pState, Level pLevel, BlockPos pPos, @Nullable BlockEntity pBlockEntity, Entity pEntity, ItemStack pTool) {
        if (pLevel instanceof ServerLevel) {
            getDrops(pState, (ServerLevel) pLevel, pPos, pBlockEntity, pEntity, pTool)
                    .forEach(p_49925_ -> {
                        popResource(pLevel, pPos, p_49925_);
                    });
            pState.spawnAfterBreak((ServerLevel) pLevel, pPos, pTool, true);
        }
    }

    public static void popResource(Level pLevel, BlockPos pPos, ItemStack pStack) {
        float f = EntityType.ITEM.getHeight() / 2.0F;
        net.minecraft.world.phys.SectorVec3 position =
                net.minecraft.world.phys.SectorVec3.fromBlockAndFraction(
                        pPos.getX(),
                        0.5D + Mth.nextDouble(pLevel.random, -0.25D, 0.25D),
                        (double) pPos.getY() + 0.5D + Mth.nextDouble(pLevel.random, -0.25D, 0.25D) - (double) f,
                        pPos.getZ(),
                        0.5D + Mth.nextDouble(pLevel.random, -0.25D, 0.25D));
        popResource(pLevel, () -> new ItemEntity(pLevel, position, pStack), pStack);
    }

    public static void popResourceFromFace(Level pLevel, BlockPos pPos, Direction pDirection, ItemStack pStack) {
        long i = pDirection.getStepX();
        int j = pDirection.getStepY();
        long k = pDirection.getStepZ();
        float f = EntityType.ITEM.getWidth() / 2.0F;
        float f1 = EntityType.ITEM.getHeight() / 2.0F;
        double offsetX = 0.5D + (i == 0 ? Mth.nextDouble(pLevel.random, -0.25D, 0.25D) : (double) ((float) i * (0.5F + f)));
        double offsetY = 0.5D + (j == 0 ? Mth.nextDouble(pLevel.random, -0.25D, 0.25D) : (double) ((float) j * (0.5F + f1))) - (double) f1;
        double offsetZ = 0.5D + (k == 0 ? Mth.nextDouble(pLevel.random, -0.25D, 0.25D) : (double) ((float) k * (0.5F + f)));
        double d3 = i == 0 ? Mth.nextDouble(pLevel.random, -0.1D, 0.1D) : (double) i * 0.1D;
        double d4 = j == 0 ? Mth.nextDouble(pLevel.random, 0.0D, 0.1D) : (double) j * 0.1D + 0.1D;
        double d5 = k == 0 ? Mth.nextDouble(pLevel.random, -0.1D, 0.1D) : (double) k * 0.1D;
        net.minecraft.world.phys.SectorVec3 position = net.minecraft.world.phys.SectorVec3.fromBlockAndFraction(pPos.getX(), offsetX, (double) pPos.getY() + offsetY, pPos.getZ(), offsetZ);
        popResource(pLevel, () -> new ItemEntity(pLevel, position, pStack, d3, d4, d5), pStack);
    }

    private static void popResource(Level pLevel, Supplier<ItemEntity> pItemEntitySupplier, ItemStack pStack) {
        if (!pLevel.isClientSide && !pStack.isEmpty() && pLevel.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)) {
            ItemEntity itementity = pItemEntitySupplier.get();
            itementity.setDefaultPickUpDelay();
            pLevel.addFreshEntity(itementity);
        }
    }

    protected void popExperience(ServerLevel pLevel, BlockPos pPos, int pAmount) {
        if (pLevel.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)) {
            ExperienceOrb.award(pLevel, Vec3.atCenterOf(pPos), pAmount);
        }
    }

    public float getExplosionResistance() {
        return this.explosionResistance;
    }

    public void wasExploded(Level pLevel, BlockPos pPos, Explosion pExplosion) {}

    public void stepOn(Level pLevel, BlockPos pPos, BlockState pState, Entity pEntity) {}

    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext pContext) {
        return this.defaultBlockState();
    }

    public void playerDestroy(Level pLevel, Player pPlayer, BlockPos pPos, BlockState pState, @Nullable BlockEntity pBlockEntity, ItemStack pTool) {
        pPlayer.awardStat(Stats.BLOCK_MINED.get(this));
        pPlayer.causeFoodExhaustion(0.005F);
        dropResources(pState, pLevel, pPos, pBlockEntity, pPlayer, pTool);
    }

    public void setPlacedBy(Level pLevel, BlockPos pPos, BlockState pState, @Nullable LivingEntity pPlacer, ItemStack pStack) {}

    public boolean isPossibleToRespawnInThis() {
        return !this.material.isSolid() && !this.material.isLiquid();
    }

    public MutableComponent getName() {
        return Component.translatable(this.getDescriptionId());
    }

    public String getDescriptionId() {
        if (this.descriptionId == null) {
            this.descriptionId = Util.makeDescriptionId("block", Registry.BLOCK.getKey(this));
        }

        return this.descriptionId;
    }

    public void fallOn(Level pLevel, BlockState pState, BlockPos pPos, Entity pEntity, float pFallDistance) {
        pEntity.causeFallDamage(pFallDistance, 1.0F, DamageSource.FALL);
    }

    public void updateEntityAfterFallOn(BlockGetter pLevel, Entity pEntity) {
        pEntity.setDeltaMovement(pEntity.getDeltaMovement().multiply(1.0D, 0.0D, 1.0D));
    }

    public ItemStack getCloneItemStack(BlockGetter pLevel, BlockPos pPos, BlockState pState) {
        return new ItemStack(this);
    }

    public void fillItemCategory(CreativeModeTab pTab, NonNullList<ItemStack> pItems) {
        pItems.add(new ItemStack(this));
    }

    public float getFriction() {
        return this.friction;
    }

    public float getSpeedFactor() {
        return this.speedFactor;
    }

    public float getJumpFactor() {
        return this.jumpFactor;
    }

    protected void spawnDestroyParticles(Level pLevel, Player pPlayer, BlockPos pPos, BlockState pState) {
        pLevel.levelEvent(pPlayer, 2001, pPos, getId(pState));
    }

    public void playerWillDestroy(Level pLevel, BlockPos pPos, BlockState pState, Player pPlayer) {
        this.spawnDestroyParticles(pLevel, pPlayer, pPos, pState);
        if (pState.is(BlockTags.GUARDED_BY_PIGLINS)) {
            PiglinAi.angerNearbyPiglins(pPlayer, false);
        }

        pLevel.gameEvent(GameEvent.BLOCK_DESTROY, pPos, GameEvent.Context.of(pPlayer, pState));
    }

    public void handlePrecipitation(BlockState pState, Level pLevel, BlockPos pPos, Biome.Precipitation pPrecipitation) {}

    public boolean dropFromExplosion(Explosion pExplosion) {
        return true;
    }

    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> pBuilder) {}

    public StateDefinition<Block, BlockState> getStateDefinition() {
        return this.stateDefinition;
    }

    protected final void registerDefaultState(BlockState pState) {
        this.defaultBlockState = pState;
    }

    public final BlockState defaultBlockState() {
        return this.defaultBlockState;
    }

    public final BlockState withPropertiesOf(BlockState pState) {
        BlockState blockstate = this.defaultBlockState();

        for (Property<?> property : pState.getBlock().getStateDefinition().getProperties()) {
            if (blockstate.hasProperty(property)) {
                blockstate = copyProperty(pState, blockstate, property);
            }
        }

        return blockstate;
    }

    private static <T extends Comparable<T>> BlockState copyProperty(BlockState pSourceState, BlockState pTargetState, Property<T> pProperty) {
        return pTargetState.setValue(pProperty, pSourceState.getValue(pProperty));
    }

    public SoundType getSoundType(BlockState pState) {
        return this.soundType;
    }

    public Item asItem() {
        if (this.item == null) {
            this.item = Item.byBlock(this);
        }

        return this.item;
    }

    public boolean hasDynamicShape() {
        return this.dynamicShape;
    }

    public String toString() {
        return "Block{" + Registry.BLOCK.getKey(this) + "}";
    }

    public void appendHoverText(ItemStack pStack, @Nullable BlockGetter pLevel, List<Component> pTooltip, TooltipFlag pFlag) {}

    protected Block asBlock() {
        return this;
    }

    protected ImmutableMap<BlockState, VoxelShape> getShapeForEachState(Function<BlockState, VoxelShape> p_152459_) {
        return this.stateDefinition.getPossibleStates().stream().collect(ImmutableMap.toImmutableMap(Function.identity(), p_152459_));
    }

    /**
     * @deprecated
     */
    @Deprecated
    public Holder.Reference<Block> builtInRegistryHolder() {
        return this.builtInRegistryHolder;
    }

    protected void tryDropExperience(ServerLevel p_220823_, BlockPos p_220824_, ItemStack p_220825_, IntProvider p_220826_) {
        if (EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SILK_TOUCH, p_220825_) == 0) {
            int i = p_220826_.sample(p_220823_.random);
            if (i > 0) {
                this.popExperience(p_220823_, p_220824_, i);
            }
        }
    }

    public static final class BlockStatePairKey {
        private final BlockState first;
        private final BlockState second;
        private final Direction direction;

        public BlockStatePairKey(BlockState pFirst, BlockState pSecond, Direction pDirection) {
            this.first = pFirst;
            this.second = pSecond;
            this.direction = pDirection;
        }

        public boolean equals(Object pOther) {
            if (this == pOther) {
                return true;
            } else if (!(pOther instanceof Block.BlockStatePairKey)) {
                return false;
            } else {
                Block.BlockStatePairKey block$blockstatepairkey = (Block.BlockStatePairKey) pOther;
                return this.first == block$blockstatepairkey.first && this.second == block$blockstatepairkey.second && this.direction == block$blockstatepairkey.direction;
            }
        }

        public int hashCode() {
            int i = this.first.hashCode();
            i = 31 * i + this.second.hashCode();
            return 31 * i + this.direction.hashCode();
        }
    }
}
