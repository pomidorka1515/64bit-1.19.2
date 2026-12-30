package net.minecraft.server.level;

import static it.unimi.dsi.fastutil.objects.ObjectSets.EMPTY_SET;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.collect.Lists;
import com.mojang.datafixers.util.Pair;
import com.mojang.logging.LogUtils;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import it.unimi.dsi.fastutil.objects.ObjectSets;

import net.minecraft.CrashReport;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Int1088;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.DebugPackets;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.server.players.SleepStatus;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.util.CsvOutput;
import net.minecraft.util.Mth;
import net.minecraft.util.ProgressListener;
import net.minecraft.util.Unit;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ReputationEventHandler;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.village.ReputationEventType;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.animal.horse.SkeletonHorse;
import net.minecraft.world.entity.boss.EnderDragonPart;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.npc.Npc;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raids;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.CustomSpawner;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ForcedChunksSavedData;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.storage.EntityStorage;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.entity.EntityPersistentStorage;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.entity.LevelCallback;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.gameevent.DynamicGameEventListener;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.GameEventListener;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.portal.PortalForcer;
import net.minecraft.world.level.saveddata.maps.MapIndex;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.ticks.LevelTicks;

import org.slf4j.Logger;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

public class ServerLevel extends Level implements WorldGenLevel {
    public static final BlockPos END_SPAWN_POINT = new BlockPos(100, 50, 0);
    private static final int MIN_RAIN_DELAY_TIME = 12000;
    private static final int MAX_RAIN_DELAY_TIME = 180000;
    private static final int MIN_RAIN_TIME = 12000;
    private static final int MAX_RAIN_TIME = 24000;
    private static final int MIN_THUNDER_DELAY_TIME = 12000;
    private static final int MAX_THUNDER_DELAY_TIME = 180000;
    private static final int MIN_THUNDER_TIME = 3600;
    private static final int MAX_THUNDER_TIME = 15600;
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int EMPTY_TIME_NO_TICK = 300;
    private static final int MAX_SCHEDULED_TICKS_PER_TICK = 65536;
    final List<ServerPlayer> players = Lists.newArrayList();
    private final ServerChunkCache chunkSource;
    private final MinecraftServer server;
    private final ServerLevelData serverLevelData;
    final EntityTickList entityTickList = new EntityTickList();
    private final PersistentEntitySectionManager<Entity> entityManager;
    public boolean noSave;
    private final SleepStatus sleepStatus;
    private int emptyTime;
    private final PortalForcer portalForcer;
    private final LevelTicks<Block> blockTicks = new LevelTicks<>(this::isPositionTickingWithEntitiesLoaded, this.getProfilerSupplier());
    private final LevelTicks<Fluid> fluidTicks = new LevelTicks<>(this::isPositionTickingWithEntitiesLoaded, this.getProfilerSupplier());
    final Set<Mob> navigatingMobs = new ObjectOpenHashSet<>();
    volatile boolean isUpdatingNavigations;
    protected final Raids raids;
    private final ObjectLinkedOpenHashSet<BlockEventData> blockEvents = new ObjectLinkedOpenHashSet<>();
    private final List<BlockEventData> blockEventsToReschedule = new ArrayList<>(64);
    private List<GameEvent.Message> gameEventMessages = new ArrayList<>();
    private boolean handlingTick;
    private final List<CustomSpawner> customSpawners;
    @Nullable private final EndDragonFight dragonFight;
    final Int2ObjectMap<EnderDragonPart> dragonParts = new Int2ObjectOpenHashMap<>();
    private final StructureManager structureManager;
    private final StructureCheck structureCheck;
    private final boolean tickTime;

    public ServerLevel(
            MinecraftServer pServer,
            Executor pDispatcher,
            LevelStorageSource.LevelStorageAccess pLevelStorageAccess,
            ServerLevelData pServerLevelData,
            ResourceKey<Level> pDimensionKey,
            LevelStem pLevelStem,
            ChunkProgressListener pProgressListener,
            boolean pIsDebug,
            long pSeed,
            List<CustomSpawner> pCustomSpawners,
            boolean pTickTime) {
        super(pServerLevelData, pDimensionKey, pLevelStem.typeHolder(), pServer::getProfiler, false, pIsDebug, pSeed, pServer.getMaxChainedNeighborUpdates());
        this.tickTime = pTickTime;
        this.server = pServer;
        this.customSpawners = pCustomSpawners;
        this.serverLevelData = pServerLevelData;
        ChunkGenerator chunkgenerator = pLevelStem.generator();
        boolean flag = pServer.forceSynchronousWrites();
        EntityPersistentStorage<Entity> entitypersistentstorage = new EntityStorage(this, pLevelStorageAccess.getDimensionPath(pDimensionKey).resolve("entities"), flag, pServer);
        this.entityManager = new PersistentEntitySectionManager<>(Entity.class, new ServerLevel.EntityCallbacks(), entitypersistentstorage);
        this.chunkSource =
                new ServerChunkCache(
                        this,
                        pLevelStorageAccess,
                        pServer.getStructureManager(),
                        pDispatcher,
                        chunkgenerator,
                        pServer.getPlayerList().getViewDistance(),
                        pServer.getPlayerList().getSimulationDistance(),
                        flag,
                        pProgressListener,
                        this.entityManager::updateChunkStatus);
        chunkgenerator.ensureStructuresGenerated(this.chunkSource.randomState());
        this.portalForcer = new PortalForcer(this);
        this.updateSkyBrightness();
        this.prepareWeather();
        this.getWorldBorder().setAbsoluteMaxSize(pServer.getAbsoluteMaxWorldSize());
        this.raids =
                this.getDataStorage()
                        .computeIfAbsent(
                                p_184095_ -> {
                                    return Raids.load(this, p_184095_);
                                },
                                () -> {
                                    return new Raids(this);
                                },
                                Raids.getFileId(this.dimensionTypeRegistration()));
        if (!pServer.isSingleplayer()) {
            pServerLevelData.setGameType(pServer.getDefaultGameType());
        }

        long i = pServer.getWorldData().worldGenSettings().seed();
        this.structureCheck = new StructureCheck(this.chunkSource.chunkScanner(), this.registryAccess(), pServer.getStructureManager(), chunkgenerator, this.chunkSource.randomState(), this, chunkgenerator.getBiomeSource(), i);
        this.structureManager = new StructureManager(this, pServer.getWorldData().worldGenSettings(), this.structureCheck);
        if (this.dimension() == Level.END && this.dimensionTypeRegistration().is(BuiltinDimensionTypes.END)) {
            this.dragonFight = new EndDragonFight(this, i, pServer.getWorldData().endDragonFightData());
        } else {
            this.dragonFight = null;
        }

        this.sleepStatus = new SleepStatus();
    }

    public void setWeatherParameters(int pClearTime, int pWeatherTime, boolean pIsRaining, boolean pIsThundering) {
        this.serverLevelData.setClearWeatherTime(pClearTime);
        this.serverLevelData.setRainTime(pWeatherTime);
        this.serverLevelData.setThunderTime(pWeatherTime);
        this.serverLevelData.setRaining(pIsRaining);
        this.serverLevelData.setThundering(pIsThundering);
    }

    public Holder<Biome> getUncachedNoiseBiome(Int1088 pX, int pY, Int1088 pZ) {
        try (var ignored = net.minecraft.world.level.levelgen.EndRingsMode.openIfAbsent(this.server.getWorldData().endRings())) {
            return this.getChunkSource().getGenerator().getBiomeSource().getNoiseBiome(pX, pY, pZ, this.getChunkSource().randomState().sampler());
        }
    }

    public StructureManager structureManager() {
        return this.structureManager;
    }

    public void tick(BooleanSupplier pHasTimeLeft) {
        ProfilerFiller profilerfiller = this.getProfiler();
        this.handlingTick = true;
        profilerfiller.push("world border");
        this.getWorldBorder().tick();
        profilerfiller.popPush("weather");
        this.advanceWeatherCycle();
        int i = this.getGameRules().getInt(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE);
        if (this.sleepStatus.areEnoughSleeping(i) && this.sleepStatus.areEnoughDeepSleeping(i, this.players)) {
            if (this.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)) {
                long j = this.levelData.getDayTime() + 24000L;
                this.setDayTime(j - j % 24000L);
            }

            this.wakeUpAllPlayers();
            if (this.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE) && this.isRaining()) {
                this.resetWeatherCycle();
            }
        }

        this.updateSkyBrightness();
        this.tickTime();
        profilerfiller.popPush("tickPending");
        if (!this.isDebug()) {
            long k = this.getGameTime();
            profilerfiller.push("blockTicks");
            this.blockTicks.tick(k, 65536, this::tickBlock);
            profilerfiller.popPush("fluidTicks");
            this.fluidTicks.tick(k, 65536, this::tickFluid);
            profilerfiller.pop();
        }

        profilerfiller.popPush("raid");
        this.raids.tick();
        profilerfiller.popPush("chunkSource");
        this.getChunkSource().tick(pHasTimeLeft, true);
        profilerfiller.popPush("blockEvents");
        this.runBlockEvents();
        this.handlingTick = false;
        profilerfiller.pop();
        boolean flag = !this.players.isEmpty() || !this.getForcedChunks().isEmpty();
        if (flag) {
            this.resetEmptyTime();
        }

        if (flag || this.emptyTime++ < 300) {
            profilerfiller.push("entities");
            if (this.dragonFight != null) {
                profilerfiller.push("dragonFight");
                this.dragonFight.tick();
                profilerfiller.pop();
            }

            this.entityTickList.forEach(p_184065_ -> {
                if (!p_184065_.isRemoved()) {
                    if (this.shouldDiscardEntity(p_184065_)) {
                        p_184065_.discard();
                    } else {
                        profilerfiller.push("checkDespawn");
                        p_184065_.checkDespawn();
                        profilerfiller.pop();
                        if (this.chunkSource.chunkMap.getDistanceManager().inEntityTickingRange(p_184065_.chunkPosition())) {
                            Entity entity = p_184065_.getVehicle();
                            if (entity != null) {
                                if (!entity.isRemoved() && entity.hasPassenger(p_184065_)) {
                                    return;
                                }

                                p_184065_.stopRiding();
                            }

                            profilerfiller.push("tick");
                            this.guardEntityTick(this::tickNonPassenger, p_184065_);
                            profilerfiller.pop();
                        }
                    }
                }
            });
            profilerfiller.pop();
            this.tickBlockEntities();
        }

        profilerfiller.push("entityManagement");
        this.entityManager.tick();
        profilerfiller.popPush("gameEvents");
        this.sendGameEvents();
        profilerfiller.pop();
    }

    public boolean shouldTickBlocksAt(ChunkPos pChunkPos) {
        return this.chunkSource.chunkMap.getDistanceManager().inBlockTickingRange(pChunkPos);
    }

    protected void tickTime() {
        if (this.tickTime) {
            long i = this.levelData.getGameTime() + 1L;
            this.serverLevelData.setGameTime(i);
            this.serverLevelData.getScheduledEvents().tick(this.server, i);
            if (this.levelData.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)) {
                this.setDayTime(this.levelData.getDayTime() + 1L);
            }
        }
    }

    public void setDayTime(long pTime) {
        this.serverLevelData.setDayTime(pTime);
    }

    public void tickCustomSpawners(boolean pSpawnEnemies, boolean pSpawnFriendlies) {
        for (CustomSpawner customspawner : this.customSpawners) {
            customspawner.tick(this, pSpawnEnemies, pSpawnFriendlies);
        }
    }

    private boolean shouldDiscardEntity(Entity pEntity) {
        if (this.server.isSpawningAnimals() || !(pEntity instanceof Animal) && !(pEntity instanceof WaterAnimal)) {
            return !this.server.areNpcsEnabled() && pEntity instanceof Npc;
        } else {
            return true;
        }
    }

    private void wakeUpAllPlayers() {
        this.sleepStatus.removeAllSleepers();
        this.players.stream()
                .filter(LivingEntity::isSleeping)
                .collect(Collectors.toList())
                .forEach(p_184116_ -> {
                    p_184116_.stopSleepInBed(false, false);
                });
    }

    public void tickChunk(LevelChunk pChunk, int pRandomTickSpeed) {
        ChunkPos chunkpos = pChunk.getPos();
        boolean flag = this.isRaining();
        Int1088 i = chunkpos.getMinBlockX();
        Int1088 j = chunkpos.getMinBlockZ();
        ProfilerFiller profilerfiller = this.getProfiler();
        profilerfiller.push("thunder");
        if (flag && this.isThundering() && this.random.nextInt(100000) == 0) {
            BlockPos blockpos = this.findLightningTargetAround(this.getBlockRandomPos(i, 0, j, 15));
            if (this.isRainingAt(blockpos)) {
                DifficultyInstance difficultyinstance = this.getCurrentDifficultyAt(blockpos);
                boolean flag1 =
                        this.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                                && this.random.nextDouble() < (double) difficultyinstance.getEffectiveDifficulty() * 0.01D
                                && !this.getBlockState(blockpos.below()).is(Blocks.LIGHTNING_ROD);
                if (flag1) {
                    SkeletonHorse skeletonhorse = EntityType.SKELETON_HORSE.create(this);
                    skeletonhorse.setTrap(true);
                    skeletonhorse.setAge(0);
                    skeletonhorse.applyExactPosition(SectorVec3.fromBlockAndFraction(blockpos.getX(), 0.0D, blockpos.getY(), blockpos.getZ(), 0.0D));
                    this.addFreshEntity(skeletonhorse);
                }

                LightningBolt lightningbolt = EntityType.LIGHTNING_BOLT.create(this);
                lightningbolt.moveTo(SectorVec3.fromBlockAndFraction(blockpos.getX(), 0.5D, blockpos.getY(), blockpos.getZ(), 0.5D), lightningbolt.getYRot(), lightningbolt.getXRot());
                lightningbolt.setVisualOnly(flag1);
                this.addFreshEntity(lightningbolt);
            }
        }

        profilerfiller.popPush("iceandsnow");
        if (this.random.nextInt(16) == 0) {
            BlockPos blockpos2 = this.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, this.getBlockRandomPos(i, 0, j, 15));
            BlockPos blockpos3 = blockpos2.below();
            Biome biome = this.getBiome(blockpos2).value();
            if (biome.shouldFreeze(this, blockpos3)) {
                this.setBlockAndUpdate(blockpos3, Blocks.ICE.defaultBlockState());
            }

            if (flag) {
                if (biome.shouldSnow(this, blockpos2)) {
                    this.setBlockAndUpdate(blockpos2, Blocks.SNOW.defaultBlockState());
                }

                BlockState blockstate1 = this.getBlockState(blockpos3);
                Biome.Precipitation biome$precipitation = biome.getPrecipitation();
                if (biome$precipitation == Biome.Precipitation.RAIN && biome.coldEnoughToSnow(blockpos3)) {
                    biome$precipitation = Biome.Precipitation.SNOW;
                }

                blockstate1.getBlock().handlePrecipitation(blockstate1, this, blockpos3, biome$precipitation);
            }
        }

        profilerfiller.popPush("tickBlocks");
        if (pRandomTickSpeed > 0) {
            for (LevelChunkSection levelchunksection : pChunk.getSections()) {
                if (levelchunksection.isRandomlyTicking()) {
                    int l = levelchunksection.bottomBlockY();

                    for (int k = 0; k < pRandomTickSpeed; ++k) {
                        int randomBits = this.nextBlockRandomBits();
                        profilerfiller.push("randomTick");
                        BlockState blockstate = levelchunksection.getBlockState(randomBits & 15, randomBits >> 16 & 15, randomBits >> 8 & 15);
                        FluidState fluidstate = blockstate.getFluidState();
                        // Callbacks may retain their argument. Only allocate when needed,
                        // but keep the position immutable and shared by both callbacks.
                        BlockPos blockpos1 = blockstate.isRandomlyTicking() || fluidstate.isRandomlyTicking() ? this.blockRandomPos(i, l, j, 15, randomBits) : null;
                        if (blockstate.isRandomlyTicking()) {
                            blockstate.randomTick(this, blockpos1, this.random);
                        }

                        if (fluidstate.isRandomlyTicking()) {
                            fluidstate.randomTick(this, blockpos1, this.random);
                        }

                        profilerfiller.pop();
                    }
                }
            }
        }

        profilerfiller.pop();
    }

    public BlockPos getBlockRandomPos(Int1088 pX, int pY, Int1088 pZ, int pYMask) {
        return this.blockRandomPos(pX, pY, pZ, pYMask, this.nextBlockRandomBits());
    }

    private BlockPos blockRandomPos(Int1088 x, int y, Int1088 z, int yMask, int bits) {
        int dx = bits & 15, dz = bits >> 8 & 15;
        int blockY = y + (bits >> 16 & yMask);
        if (x.fitsLong() && z.fitsLong() && x.lowLimb() <= Long.MAX_VALUE - dx && z.lowLimb() <= Long.MAX_VALUE - dz) {
            return new BlockPos(x.lowLimb() + dx, blockY, z.lowLimb() + dz);
        }
        return new BlockPos(WorldBounds.addBlockOffset(x, dx), blockY, WorldBounds.addBlockOffset(z, dz));
    }

    private Optional<BlockPos> findLightningRod(BlockPos pPos) {
        Optional<BlockPos> optional =
                this.getPoiManager()
                        .findClosest(
                                p_215059_ -> {
                                    return p_215059_.is(PoiTypes.LIGHTNING_ROD);
                                },
                                p_184055_ -> {
                                    return p_184055_.getY() == this.getHeightmapPos(Heightmap.Types.WORLD_SURFACE, p_184055_).getY() - 1;
                                },
                                pPos,
                                128,
                                PoiManager.Occupancy.ANY);
        return optional.map(p_184053_ -> {
            return p_184053_.above(1);
        });
    }

    protected BlockPos findLightningTargetAround(BlockPos pPos) {
        BlockPos blockpos = this.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, pPos);
        Optional<BlockPos> optional = this.findLightningRod(blockpos);
        if (optional.isPresent()) {
            return optional.get();
        } else {
            AABB aabb = (new AABB(blockpos, new BlockPos(blockpos.getX(), this.getMaxBuildHeight(), blockpos.getZ()))).inflate(3.0D);
            List<LivingEntity> list =
                    this.getEntitiesOfClass(
                            LivingEntity.class,
                            aabb,
                            p_184067_ -> {
                                return p_184067_ != null && p_184067_.isAlive() && this.canSeeSky(p_184067_.blockPosition());
                            });
            if (!list.isEmpty()) {
                return list.get(this.random.nextInt(list.size())).blockPosition();
            } else {
                if (blockpos.getY() == this.getMinBuildHeight() - 1) {
                    blockpos = blockpos.above(2);
                }

                return blockpos;
            }
        }
    }

    public boolean isHandlingTick() {
        return this.handlingTick;
    }

    public boolean canSleepThroughNights() {
        return this.getGameRules().getInt(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE) <= 100;
    }

    private void announceSleepStatus() {
        if (this.canSleepThroughNights()) {
            if (!this.getServer().isSingleplayer() || this.getServer().isPublished()) {
                int i = this.getGameRules().getInt(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE);
                Component component;
                if (this.sleepStatus.areEnoughSleeping(i)) {
                    component = Component.translatable("sleep.skipping_night");
                } else {
                    component = Component.translatable("sleep.players_sleeping", this.sleepStatus.amountSleeping(), this.sleepStatus.sleepersNeeded(i));
                }

                for (ServerPlayer serverplayer : this.players) {
                    serverplayer.displayClientMessage(component, true);
                }
            }
        }
    }

    public void updateSleepingPlayerList() {
        if (!this.players.isEmpty() && this.sleepStatus.update(this.players)) {
            this.announceSleepStatus();
        }
    }

    public ServerScoreboard getScoreboard() {
        return this.server.getScoreboard();
    }

    private void advanceWeatherCycle() {
        boolean flag = this.isRaining();
        if (this.dimensionType().hasSkyLight()) {
            if (this.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE)) {
                int i = this.serverLevelData.getClearWeatherTime();
                int j = this.serverLevelData.getThunderTime();
                int k = this.serverLevelData.getRainTime();
                boolean flag1 = this.levelData.isThundering();
                boolean flag2 = this.levelData.isRaining();
                if (i > 0) {
                    --i;
                    j = flag1 ? 0 : 1;
                    k = flag2 ? 0 : 1;
                    flag1 = false;
                    flag2 = false;
                } else {
                    if (j > 0) {
                        --j;
                        if (j == 0) {
                            flag1 = !flag1;
                        }
                    } else if (flag1) {
                        j = Mth.randomBetweenInclusive(this.random, 3600, 15600);
                    } else {
                        j = Mth.randomBetweenInclusive(this.random, 12000, 180000);
                    }

                    if (k > 0) {
                        --k;
                        if (k == 0) {
                            flag2 = !flag2;
                        }
                    } else if (flag2) {
                        k = Mth.randomBetweenInclusive(this.random, 12000, 24000);
                    } else {
                        k = Mth.randomBetweenInclusive(this.random, 12000, 180000);
                    }
                }

                this.serverLevelData.setThunderTime(j);
                this.serverLevelData.setRainTime(k);
                this.serverLevelData.setClearWeatherTime(i);
                this.serverLevelData.setThundering(flag1);
                this.serverLevelData.setRaining(flag2);
            }

            this.oThunderLevel = this.thunderLevel;
            if (this.levelData.isThundering()) {
                this.thunderLevel += 0.01F;
            } else {
                this.thunderLevel -= 0.01F;
            }

            this.thunderLevel = Mth.clamp(this.thunderLevel, 0.0F, 1.0F);
            this.oRainLevel = this.rainLevel;
            if (this.levelData.isRaining()) {
                this.rainLevel += 0.01F;
            } else {
                this.rainLevel -= 0.01F;
            }

            this.rainLevel = Mth.clamp(this.rainLevel, 0.0F, 1.0F);
        }

        if (this.oRainLevel != this.rainLevel) {
            this.server.getPlayerList().broadcastAll(new ClientboundGameEventPacket(ClientboundGameEventPacket.RAIN_LEVEL_CHANGE, this.rainLevel), this.dimension());
        }

        if (this.oThunderLevel != this.thunderLevel) {
            this.server.getPlayerList().broadcastAll(new ClientboundGameEventPacket(ClientboundGameEventPacket.THUNDER_LEVEL_CHANGE, this.thunderLevel), this.dimension());
        }

        if (flag != this.isRaining()) {
            if (flag) {
                this.server.getPlayerList().broadcastAll(new ClientboundGameEventPacket(ClientboundGameEventPacket.STOP_RAINING, 0.0F));
            } else {
                this.server.getPlayerList().broadcastAll(new ClientboundGameEventPacket(ClientboundGameEventPacket.START_RAINING, 0.0F));
            }

            this.server.getPlayerList().broadcastAll(new ClientboundGameEventPacket(ClientboundGameEventPacket.RAIN_LEVEL_CHANGE, this.rainLevel));
            this.server.getPlayerList().broadcastAll(new ClientboundGameEventPacket(ClientboundGameEventPacket.THUNDER_LEVEL_CHANGE, this.thunderLevel));
        }
    }

    private void resetWeatherCycle() {
        this.serverLevelData.setRainTime(0);
        this.serverLevelData.setRaining(false);
        this.serverLevelData.setThunderTime(0);
        this.serverLevelData.setThundering(false);
    }

    public void resetEmptyTime() {
        this.emptyTime = 0;
    }

    private void tickFluid(BlockPos p_184077_, Fluid p_184078_) {
        FluidState fluidstate = this.getFluidState(p_184077_);
        if (fluidstate.is(p_184078_)) {
            fluidstate.tick(this, p_184077_);
        }
    }

    private void tickBlock(BlockPos p_184113_, Block p_184114_) {
        BlockState blockstate = this.getBlockState(p_184113_);
        if (blockstate.is(p_184114_)) {
            blockstate.tick(this, p_184113_, this.random);
        }
    }

    public void tickNonPassenger(Entity p_8648_) {
        p_8648_.setOldPosAndRot();
        ProfilerFiller profilerfiller = this.getProfiler();
        ++p_8648_.tickCount;
        this.getProfiler()
                .push(() -> {
                    return Registry.ENTITY_TYPE.getKey(p_8648_.getType()).toString();
                });
        profilerfiller.incrementCounter("tickNonPassenger");
        p_8648_.tick();
        this.getProfiler().pop();

        for (Entity entity : p_8648_.getPassengers()) {
            this.tickPassenger(p_8648_, entity);
        }
    }

    private void tickPassenger(Entity pRidingEntity, Entity pPassengerEntity) {
        if (!pPassengerEntity.isRemoved() && pPassengerEntity.getVehicle() == pRidingEntity) {
            if (pPassengerEntity instanceof Player || this.entityTickList.contains(pPassengerEntity)) {
                pPassengerEntity.setOldPosAndRot();
                ++pPassengerEntity.tickCount;
                ProfilerFiller profilerfiller = this.getProfiler();
                profilerfiller.push(() -> {
                    return Registry.ENTITY_TYPE.getKey(pPassengerEntity.getType()).toString();
                });
                profilerfiller.incrementCounter("tickPassenger");
                pPassengerEntity.rideTick();
                profilerfiller.pop();

                for (Entity entity : pPassengerEntity.getPassengers()) {
                    this.tickPassenger(pPassengerEntity, entity);
                }
            }
        } else {
            pPassengerEntity.stopRiding();
        }
    }

    public boolean mayInteract(Player pPlayer, BlockPos pPos) {
        return !this.server.isUnderSpawnProtection(this, pPos, pPlayer) && this.getWorldBorder().isWithinBounds(pPos);
    }

    public void save(@Nullable ProgressListener pProgress, boolean pFlush, boolean pSkipSave) {
        ServerChunkCache serverchunkcache = this.getChunkSource();
        if (!pSkipSave) {
            if (pProgress != null) {
                pProgress.progressStartNoAbort(Component.translatable("menu.savingLevel"));
            }

            this.saveLevelData();
            if (pProgress != null) {
                pProgress.progressStage(Component.translatable("menu.savingChunks"));
            }

            serverchunkcache.save(pFlush);
            if (pFlush) {
                this.entityManager.saveAll();
            } else {
                this.entityManager.autoSave();
            }
        }
    }

    private void saveLevelData() {
        if (this.dragonFight != null) {
            this.server.getWorldData().setEndDragonFightData(this.dragonFight.saveData());
        }

        this.getChunkSource().getDataStorage().save();
    }

    public <T extends Entity> List<? extends T> getEntities(EntityTypeTest<Entity, T> p_143281_, Predicate<? super T> p_143282_) {
        List<T> list = Lists.newArrayList();
        this.getEntities()
                .get(
                        p_143281_,
                        p_184091_ -> {
                            if (p_143282_.test(p_184091_)) {
                                list.add(p_184091_);
                            }
                        });
        return list;
    }

    public List<? extends EnderDragon> getDragons() {
        return this.getEntities(EntityType.ENDER_DRAGON, LivingEntity::isAlive);
    }

    public List<ServerPlayer> getPlayers(Predicate<? super ServerPlayer> pPredicate) {
        List<ServerPlayer> list = Lists.newArrayList();

        for (ServerPlayer serverplayer : this.players) {
            if (pPredicate.test(serverplayer)) {
                list.add(serverplayer);
            }
        }

        return list;
    }

    @Nullable
    public ServerPlayer getRandomPlayer() {
        List<ServerPlayer> list = this.getPlayers(LivingEntity::isAlive);
        return list.isEmpty() ? null : list.get(this.random.nextInt(list.size()));
    }

    public boolean addFreshEntity(Entity pEntity) {
        return this.addEntity(pEntity);
    }

    public boolean addWithUUID(Entity pEntity) {
        return this.addEntity(pEntity);
    }

    public void addDuringTeleport(Entity pEntity) {
        this.addEntity(pEntity);
    }

    public void addDuringCommandTeleport(ServerPlayer pPlayer) {
        this.addPlayer(pPlayer);
    }

    public void addDuringPortalTeleport(ServerPlayer pPlayer) {
        this.addPlayer(pPlayer);
    }

    public void addNewPlayer(ServerPlayer pPlayer) {
        this.addPlayer(pPlayer);
    }

    public void addRespawnedPlayer(ServerPlayer pPlayer) {
        this.addPlayer(pPlayer);
    }

    private void addPlayer(ServerPlayer pPlayer) {
        Entity entity = this.getEntities().get(pPlayer.getUUID());
        if (entity != null) {
            LOGGER.warn("Force-added player with duplicate UUID {}", (Object) pPlayer.getUUID().toString());
            entity.unRide();
            this.removePlayerImmediately((ServerPlayer) entity, Entity.RemovalReason.DISCARDED);
        }

        this.entityManager.addNewEntity(pPlayer);
    }

    private boolean addEntity(Entity pEntity) {
        if (pEntity.isRemoved()) {
            LOGGER.warn("Tried to add entity {} but it was marked as removed already", (Object) EntityType.getKey(pEntity.getType()));
            return false;
        } else {
            return this.entityManager.addNewEntity(pEntity);
        }
    }

    public boolean tryAddFreshEntityWithPassengers(Entity pEntity) {
        if (pEntity.getSelfAndPassengers().map(Entity::getUUID).anyMatch(this.entityManager::isLoaded)) {
            return false;
        } else {
            this.addFreshEntityWithPassengers(pEntity);
            return true;
        }
    }

    public void unload(LevelChunk pChunk) {
        pChunk.clearAllBlockEntities();
        pChunk.unregisterTickContainerFromLevel(this);
    }

    public void removePlayerImmediately(ServerPlayer pPlayer, Entity.RemovalReason pReason) {
        pPlayer.remove(pReason);
    }

    public void destroyBlockProgress(int pBreakerId, BlockPos pPos, int pProgress) {
        for (ServerPlayer serverplayer : this.server.getPlayerList().getPlayers()) {
            if (serverplayer != null && serverplayer.level == this && serverplayer.getId() != pBreakerId) {
                if (serverplayer.distanceToSqr(SectorVec3.fromBlockAndFraction(pPos.getX(), 0.0D, pPos.getY(), pPos.getZ(), 0.0D)) < 1024.0D) {
                    serverplayer.connection.send(new ClientboundBlockDestructionPacket(pBreakerId, pPos, pProgress));
                }
            }
        }
    }

    @Override
    public void playSeededSound(@Nullable Player player, SectorVec3 position, SoundEvent sound, SoundSource source, float volume, float pitch, long seed) {
        this.server.getPlayerList().broadcast(player, position, (double) sound.getRange(volume), this.dimension(), new ClientboundSoundPacket(sound, source, position, volume, pitch, seed));
    }

    public void playSeededSound(@Nullable Player pPlayer, Entity pEntity, SoundEvent pSoundEvent, SoundSource pSoundSource, float pVolume, float pPitch, long pSeed) {
        this.server.getPlayerList().broadcast(pPlayer, pEntity.exactPosition(), (double) pSoundEvent.getRange(pVolume), this.dimension(), new ClientboundSoundEntityPacket(pSoundEvent, pSoundSource, pEntity, pVolume, pPitch, pSeed));
    }

    public void globalLevelEvent(int pId, BlockPos pPos, int pData) {
        this.server.getPlayerList().broadcastAll(new ClientboundLevelEventPacket(pId, pPos, pData, true));
    }

    public void levelEvent(@Nullable Player pPlayer, int pType, BlockPos pPos, int pData) {
        this.server.getPlayerList().broadcast(pPlayer, SectorVec3.fromBlockAndFraction(pPos.getX(), 0.0D, pPos.getY(), pPos.getZ(), 0.0D), 64.0D, this.dimension(), new ClientboundLevelEventPacket(pType, pPos, pData, false));
    }

    public int getLogicalHeight() {
        return this.dimensionType().logicalHeight();
    }

    public void gameEvent(GameEvent pEvent, Vec3 pPosition, GameEvent.Context pContext) {
        this.gameEvent(pEvent, SectorVec3.fromApproximate(pPosition), pContext);
    }

    @Override
    public void gameEvent(GameEvent pEvent, SectorVec3 exactPosition, GameEvent.Context pContext) {
        Vec3 pPosition = exactPosition.toExactVec3();
        int i = pEvent.getNotificationRadius();
        BlockPos blockpos = new BlockPos(exactPosition.blockX(), Mth.floor(exactPosition.y()), exactPosition.blockZ());
        Int1088 j = SectionPos.blockToSectionCoord(WorldBounds.subtractBlockOffset(blockpos.getX(), i));
        int k = SectionPos.blockToSectionCoord(blockpos.getY() - i);
        Int1088 l = SectionPos.blockToSectionCoord(WorldBounds.subtractBlockOffset(blockpos.getZ(), i));
        Int1088 i1 = SectionPos.blockToSectionCoord(WorldBounds.addBlockOffset(blockpos.getX(), i));
        int j1 = SectionPos.blockToSectionCoord(blockpos.getY() + i);
        Int1088 k1 = SectionPos.blockToSectionCoord(WorldBounds.addBlockOffset(blockpos.getZ(), i));
        List<GameEvent.Message> list = new ArrayList<>();
        boolean flag = false;

        boolean moreX = j.compareTo(i1) <= 0;
        for (Int1088 l1 = j; moreX; moreX = l1.compareTo(i1) < 0, l1 = WorldBounds.addChunkOffset(l1, 1L)) {
            boolean moreZ = l.compareTo(k1) <= 0;
            for (Int1088 i2 = l; moreZ; moreZ = i2.compareTo(k1) < 0, i2 = WorldBounds.addChunkOffset(i2, 1L)) {
                ChunkAccess chunkaccess = this.getChunkSource().getChunkNow(l1, i2);
                if (chunkaccess != null) {
                    for (int j2 = k; j2 <= j1; ++j2) {
                        flag |=
                                chunkaccess
                                        .getEventDispatcher(j2)
                                        .walkListeners(
                                                pEvent,
                                                exactPosition,
                                                pContext,
                                                (p_215067_, p_215068_) -> {
                                                    (p_215067_.handleEventsImmediately() ? list : this.gameEventMessages).add(new GameEvent.Message(pEvent, pPosition, pContext, p_215067_, p_215068_));
                                                });
                    }
                }
            }
        }

        if (!list.isEmpty()) {
            this.handleGameEventMessagesInQueue(list);
        }

        if (flag) {
            DebugPackets.sendGameEventInfo(this, pEvent, pPosition);
        }
    }

    private void sendGameEvents() {
        if (!this.gameEventMessages.isEmpty()) {
            List<GameEvent.Message> list = this.gameEventMessages;
            this.gameEventMessages = new ArrayList<>();
            this.handleGameEventMessagesInQueue(list);
        }
    }

    private void handleGameEventMessagesInQueue(List<GameEvent.Message> p_215061_) {
        Collections.sort(p_215061_);

        for (GameEvent.Message gameevent$message : p_215061_) {
            GameEventListener gameeventlistener = gameevent$message.recipient();
            gameeventlistener.handleGameEvent(this, gameevent$message);
        }
    }

    public void sendBlockUpdated(BlockPos pPos, BlockState pOldState, BlockState pNewState, int pFlags) {
        if (this.isUpdatingNavigations) {
            String s = "recursive call to sendBlockUpdated";
            Util.logAndPauseIfInIde("recursive call to sendBlockUpdated", new IllegalStateException("recursive call to sendBlockUpdated"));
        }

        this.getChunkSource().blockChanged(pPos);
        VoxelShape voxelshape1 = pOldState.getCollisionShape(this, pPos);
        VoxelShape voxelshape = pNewState.getCollisionShape(this, pPos);
        if (Shapes.joinIsNotEmpty(voxelshape1, voxelshape, BooleanOp.NOT_SAME)) {
            List<PathNavigation> list = new ObjectArrayList<>();

            for (Mob mob : this.navigatingMobs) {
                PathNavigation pathnavigation = mob.getNavigation();
                if (pathnavigation.shouldRecomputePath(pPos)) {
                    list.add(pathnavigation);
                }
            }

            try {
                this.isUpdatingNavigations = true;

                for (PathNavigation pathnavigation1 : list) {
                    pathnavigation1.recomputePath();
                }
            } finally {
                this.isUpdatingNavigations = false;
            }
        }
    }

    public void updateNeighborsAt(BlockPos pPos, Block pBlock) {
        this.neighborUpdater.updateNeighborsAtExceptFromFacing(pPos, pBlock, (Direction) null);
    }

    public void updateNeighborsAtExceptFromFacing(BlockPos pPos, Block pBlockType, Direction pSkipSide) {
        this.neighborUpdater.updateNeighborsAtExceptFromFacing(pPos, pBlockType, pSkipSide);
    }

    public void neighborChanged(BlockPos pPos, Block pBlock, BlockPos pFromPos) {
        this.neighborUpdater.neighborChanged(pPos, pBlock, pFromPos);
    }

    public void neighborChanged(BlockState p_215035_, BlockPos p_215036_, Block p_215037_, BlockPos p_215038_, boolean p_215039_) {
        this.neighborUpdater.neighborChanged(p_215035_, p_215036_, p_215037_, p_215038_, p_215039_);
    }

    public void broadcastEntityEvent(Entity pEntity, byte pState) {
        this.getChunkSource().broadcastAndSend(pEntity, new ClientboundEntityEventPacket(pEntity, pState));
    }

    public ServerChunkCache getChunkSource() {
        return this.chunkSource;
    }

    @Override
    public Explosion explode(@Nullable Entity source, @Nullable DamageSource damageSource, @Nullable ExplosionDamageCalculator damageCalculator, SectorVec3 position, float radius, boolean fire, Explosion.BlockInteraction blockInteraction) {
        Explosion explosion = new Explosion(this, source, damageSource, damageCalculator, position, radius, fire, blockInteraction);
        explosion.explode();
        explosion.finalizeExplosion(false);
        if (blockInteraction == Explosion.BlockInteraction.NONE) {
            explosion.clearToBlow();
        }

        for (ServerPlayer serverplayer : this.players) {
            if (serverplayer.exactPositionDistanceToSqr(position) < 4096.0D) {
                serverplayer.connection.send(new ClientboundExplodePacket(position, radius, explosion.getToBlow(), explosion.getHitPlayers().get(serverplayer)));
            }
        }

        return explosion;
    }

    public void blockEvent(BlockPos pPos, Block pBlock, int pEventID, int pEventParam) {
        this.blockEvents.add(new BlockEventData(pPos, pBlock, pEventID, pEventParam));
    }

    private void runBlockEvents() {
        this.blockEventsToReschedule.clear();

        while (!this.blockEvents.isEmpty()) {
            BlockEventData blockeventdata = this.blockEvents.removeFirst();
            if (this.shouldTickBlocksAt(blockeventdata.pos())) {
                if (this.doBlockEvent(blockeventdata)) {
                    this.server
                            .getPlayerList()
                            .broadcast(
                                    (Player) null,
                                    SectorVec3.fromBlockAndFraction(blockeventdata.pos().getX(), 0.0D, blockeventdata.pos().getY(), blockeventdata.pos().getZ(), 0.0D),
                                    64.0D,
                                    this.dimension(),
                                    new ClientboundBlockEventPacket(blockeventdata.pos(), blockeventdata.block(), blockeventdata.paramA(), blockeventdata.paramB()));
                }
            } else {
                this.blockEventsToReschedule.add(blockeventdata);
            }
        }

        this.blockEvents.addAll(this.blockEventsToReschedule);
    }

    private boolean doBlockEvent(BlockEventData pEvent) {
        BlockState blockstate = this.getBlockState(pEvent.pos());
        return blockstate.is(pEvent.block()) ? blockstate.triggerEvent(this, pEvent.pos(), pEvent.paramA(), pEvent.paramB()) : false;
    }

    public LevelTicks<Block> getBlockTicks() {
        return this.blockTicks;
    }

    public LevelTicks<Fluid> getFluidTicks() {
        return this.fluidTicks;
    }

    @Nonnull
    public MinecraftServer getServer() {
        return this.server;
    }

    public PortalForcer getPortalForcer() {
        return this.portalForcer;
    }

    public StructureTemplateManager getStructureManager() {
        return this.server.getStructureManager();
    }

    public <T extends ParticleOptions> int sendParticles(T options, SectorVec3 position, int count, double xDist, double yDist, double zDist, double maxSpeed) {
        ClientboundLevelParticlesPacket packet = new ClientboundLevelParticlesPacket(options, false, position, (float) xDist, (float) yDist, (float) zDist, (float) maxSpeed, count);
        int sent = 0;
        for (int i = 0; i < this.players.size(); ++i) {
            if (this.sendParticles(this.players.get(i), false, position, packet)) {
                ++sent;
            }
        }
        return sent;
    }

    public <T extends ParticleOptions> boolean sendParticles(ServerPlayer player, T options, boolean force, SectorVec3 position, int count, double xDist, double yDist, double zDist, double maxSpeed) {
        Packet<?> packet = new ClientboundLevelParticlesPacket(options, force, position, (float) xDist, (float) yDist, (float) zDist, (float) maxSpeed, count);
        return this.sendParticles(player, force, position, packet);
    }

    private boolean sendParticles(ServerPlayer player, boolean force, SectorVec3 position, Packet<?> packet) {
        if (player.getLevel() != this) return false;
        SectorVec3 playerPosition = player.exactPosition();
        if (playerPosition.relativeTo(position).lengthSqr() <= Mth.square(force ? 512.0D : 32.0D)) {
            player.connection.send(packet);
            return true;
        }
        return false;
    }

    @Nullable
    public Entity getEntity(int pId) {
        return this.getEntities().get(pId);
    }

    /**
     * @deprecated
     */
    @Deprecated
    @Nullable
    public Entity getEntityOrPart(int p_143318_) {
        Entity entity = this.getEntities().get(p_143318_);
        return entity != null ? entity : this.dragonParts.get(p_143318_);
    }

    @Nullable
    public Entity getEntity(UUID pUniqueId) {
        return this.getEntities().get(pUniqueId);
    }

    @Nullable
    public BlockPos findNearestMapStructure(TagKey<Structure> pStructureTag, BlockPos pPos, int pRadius, boolean pSkipExistingChunks) {
        if (!this.server.getWorldData().worldGenSettings().generateStructures()) {
            return null;
        } else {
            Optional<HolderSet.Named<Structure>> optional = this.registryAccess().registryOrThrow(Registry.STRUCTURE_REGISTRY).getTag(pStructureTag);
            if (optional.isEmpty()) {
                return null;
            } else {
                Pair<BlockPos, Holder<Structure>> pair = this.getChunkSource().getGenerator().findNearestMapStructure(this, optional.get(), pPos, pRadius, pSkipExistingChunks);
                return pair != null ? pair.getFirst() : null;
            }
        }
    }

    @Nullable
    public Pair<BlockPos, Holder<Biome>> findClosestBiome3d(Predicate<Holder<Biome>> p_215070_, BlockPos p_215071_, int p_215072_, int p_215073_, int p_215074_) {
        try (var ignored = net.minecraft.world.level.levelgen.EndRingsMode.openIfAbsent(this.server.getWorldData().endRings())) {
            return this.getChunkSource().getGenerator().getBiomeSource().findClosestBiome3d(p_215071_, p_215072_, p_215073_, p_215074_, p_215070_, this.getChunkSource().randomState().sampler(), this);
        }
    }

    public RecipeManager getRecipeManager() {
        return this.server.getRecipeManager();
    }

    public boolean noSave() {
        return this.noSave;
    }

    public RegistryAccess registryAccess() {
        return this.server.registryAccess();
    }

    public DimensionDataStorage getDataStorage() {
        return this.getChunkSource().getDataStorage();
    }

    @Nullable
    public MapItemSavedData getMapData(String pMapName) {
        return this.getServer().overworld().getDataStorage().get(MapItemSavedData::load, pMapName);
    }

    public void setMapData(String pMapId, MapItemSavedData pData) {
        this.getServer().overworld().getDataStorage().set(pMapId, pData);
    }

    public int getFreeMapId() {
        return this.getServer().overworld().getDataStorage().computeIfAbsent(MapIndex::load, MapIndex::new, "idcounts").getFreeAuxValueForMap();
    }

    public void setDefaultSpawnPos(BlockPos pPos, float pAngle) {
        ChunkPos chunkpos = new ChunkPos(new BlockPos(this.levelData.getXSpawn(), 0, this.levelData.getZSpawn()));
        this.levelData.setSpawn(pPos, pAngle);
        this.getChunkSource().removeRegionTicket(TicketType.START, chunkpos, 11, Unit.INSTANCE);
        this.getChunkSource().addRegionTicket(TicketType.START, new ChunkPos(pPos), 11, Unit.INSTANCE);
        this.getServer().getPlayerList().broadcastAll(new ClientboundSetDefaultSpawnPositionPacket(pPos, pAngle));
    }

    public ObjectSet<ChunkPos> getForcedChunks() {
        ForcedChunksSavedData forcedchunkssaveddata = this.getDataStorage().get(ForcedChunksSavedData::load, "chunks");
        return (forcedchunkssaveddata != null ? ObjectSets.unmodifiable(forcedchunkssaveddata.getChunks()) : EMPTY_SET);
    }

    public boolean setChunkForced(long pChunkX, long pChunkZ, boolean pAdd) {
        return this.setChunkForced(Int1088.fromLong(pChunkX), Int1088.fromLong(pChunkZ), pAdd);
    }

    public boolean setChunkForced(Int1088 pChunkX, Int1088 pChunkZ, boolean pAdd) {
        ForcedChunksSavedData forcedchunkssaveddata = this.getDataStorage().computeIfAbsent(ForcedChunksSavedData::load, ForcedChunksSavedData::new, "chunks");
        ChunkPos chunkpos = new ChunkPos(pChunkX, pChunkZ);
        boolean flag;
        if (pAdd) {
            flag = forcedchunkssaveddata.getChunks().add(chunkpos);
            if (flag) {
                this.getChunk(pChunkX, pChunkZ);
            }
        } else {
            flag = forcedchunkssaveddata.getChunks().remove(chunkpos);
        }

        forcedchunkssaveddata.setDirty(flag);
        if (flag) {
            this.getChunkSource().updateChunkForced(chunkpos, pAdd);
        }

        return flag;
    }

    public List<ServerPlayer> players() {
        return this.players;
    }

    public void onBlockStateChange(BlockPos pPos, BlockState pBlockState, BlockState pNewState) {
        Optional<Holder<PoiType>> optional = PoiTypes.forState(pBlockState);
        Optional<Holder<PoiType>> optional1 = PoiTypes.forState(pNewState);
        if (!Objects.equals(optional, optional1)) {
            BlockPos blockpos = pPos.immutable();
            optional.ifPresent(p_215081_ -> {
                this.getServer()
                        .execute(() -> {
                            this.getPoiManager().remove(blockpos);
                            DebugPackets.sendPoiRemovedPacket(this, blockpos);
                        });
            });
            optional1.ifPresent(p_215057_ -> {
                this.getServer()
                        .execute(() -> {
                            this.getPoiManager().add(blockpos, p_215057_);
                            DebugPackets.sendPoiAddedPacket(this, blockpos);
                        });
            });
        }
    }

    public PoiManager getPoiManager() {
        return this.getChunkSource().getPoiManager();
    }

    public boolean isVillage(BlockPos pPos) {
        return this.isCloseToVillage(pPos, 1);
    }

    public boolean isVillage(SectionPos pPos) {
        return this.isVillage(pPos.center());
    }

    public boolean isCloseToVillage(BlockPos pPos, int pSections) {
        if (pSections > 6) {
            return false;
        } else {
            return this.sectionsToVillage(SectionPos.of(pPos)) <= pSections;
        }
    }

    public int sectionsToVillage(SectionPos pPos) {
        return this.getPoiManager().sectionsToVillage(pPos);
    }

    public Raids getRaids() {
        return this.raids;
    }

    @Nullable
    public Raid getRaidAt(BlockPos pPos) {
        return this.raids.getNearbyRaid(pPos, 9216);
    }

    public boolean isRaided(BlockPos pPos) {
        return this.getRaidAt(pPos) != null;
    }

    public void onReputationEvent(ReputationEventType pType, Entity pTarget, ReputationEventHandler pHost) {
        pHost.onReputationEventFrom(pType, pTarget);
    }

    public void saveDebugReport(Path pPath) throws IOException {
        ChunkMap chunkmap = this.getChunkSource().chunkMap;
        Writer writer = Files.newBufferedWriter(pPath.resolve("stats.txt"));

        try {
            writer.write(String.format(Locale.ROOT, "spawning_chunks: %d\n", chunkmap.getDistanceManager().getNaturalSpawnChunkCount()));
            NaturalSpawner.SpawnState naturalspawner$spawnstate = this.getChunkSource().getLastSpawnState();
            if (naturalspawner$spawnstate != null) {
                for (Object2IntMap.Entry<MobCategory> entry : naturalspawner$spawnstate.getMobCategoryCounts().object2IntEntrySet()) {
                    writer.write(String.format(Locale.ROOT, "spawn_count.%s: %d\n", entry.getKey().getName(), entry.getIntValue()));
                }
            }

            writer.write(String.format(Locale.ROOT, "entities: %s\n", this.entityManager.gatherStats()));
            writer.write(String.format(Locale.ROOT, "block_entity_tickers: %d\n", this.blockEntityTickers.size()));
            writer.write(String.format(Locale.ROOT, "block_ticks: %d\n", this.getBlockTicks().count()));
            writer.write(String.format(Locale.ROOT, "fluid_ticks: %d\n", this.getFluidTicks().count()));
            writer.write("distance_manager: " + chunkmap.getDistanceManager().getDebugStatus() + "\n");
            writer.write(String.format(Locale.ROOT, "pending_tasks: %d\n", this.getChunkSource().getPendingTasksCount()));
        } catch (Throwable throwable11) {
            if (writer != null) {
                try {
                    writer.close();
                } catch (Throwable throwable5) {
                    throwable11.addSuppressed(throwable5);
                }
            }

            throw throwable11;
        }

        if (writer != null) {
            writer.close();
        }

        CrashReport crashreport = new CrashReport("Level dump", new Exception("dummy"));
        this.fillReportDetails(crashreport);
        Writer writer3 = Files.newBufferedWriter(pPath.resolve("example_crash.txt"));

        try {
            writer3.write(crashreport.getFriendlyReport());
        } catch (Throwable throwable10) {
            if (writer3 != null) {
                try {
                    writer3.close();
                } catch (Throwable throwable4) {
                    throwable10.addSuppressed(throwable4);
                }
            }

            throw throwable10;
        }

        if (writer3 != null) {
            writer3.close();
        }

        Path path = pPath.resolve("chunks.csv");
        Writer writer4 = Files.newBufferedWriter(path);

        try {
            chunkmap.dumpChunks(writer4);
        } catch (Throwable throwable9) {
            if (writer4 != null) {
                try {
                    writer4.close();
                } catch (Throwable throwable3) {
                    throwable9.addSuppressed(throwable3);
                }
            }

            throw throwable9;
        }

        if (writer4 != null) {
            writer4.close();
        }

        Path path1 = pPath.resolve("entity_chunks.csv");
        Writer writer5 = Files.newBufferedWriter(path1);

        try {
            this.entityManager.dumpSections(writer5);
        } catch (Throwable throwable8) {
            if (writer5 != null) {
                try {
                    writer5.close();
                } catch (Throwable throwable2) {
                    throwable8.addSuppressed(throwable2);
                }
            }

            throw throwable8;
        }

        if (writer5 != null) {
            writer5.close();
        }

        Path path2 = pPath.resolve("entities.csv");
        Writer writer1 = Files.newBufferedWriter(path2);

        try {
            dumpEntities(writer1, this.getEntities().getAll());
        } catch (Throwable throwable7) {
            if (writer1 != null) {
                try {
                    writer1.close();
                } catch (Throwable throwable1) {
                    throwable7.addSuppressed(throwable1);
                }
            }

            throw throwable7;
        }

        if (writer1 != null) {
            writer1.close();
        }

        Path path3 = pPath.resolve("block_entities.csv");
        Writer writer2 = Files.newBufferedWriter(path3);

        try {
            this.dumpBlockEntityTickers(writer2);
        } catch (Throwable throwable6) {
            if (writer2 != null) {
                try {
                    writer2.close();
                } catch (Throwable throwable) {
                    throwable6.addSuppressed(throwable);
                }
            }

            throw throwable6;
        }

        if (writer2 != null) {
            writer2.close();
        }
    }

    private static void dumpEntities(Writer pWriter, Iterable<Entity> pEntities) throws IOException {
        CsvOutput csvoutput = CsvOutput.builder().addColumn("x").addColumn("y").addColumn("z").addColumn("uuid").addColumn("type").addColumn("alive").addColumn("display_name").addColumn("custom_name").build(pWriter);

        for (Entity entity : pEntities) {
            Component component = entity.getCustomName();
            Component component1 = entity.getDisplayName();
            csvoutput.writeRow(
                    entity.exactPosition().formatX(6),
                    entity.getY(),
                    entity.exactPosition().formatZ(6),
                    entity.getUUID(),
                    Registry.ENTITY_TYPE.getKey(entity.getType()),
                    entity.isAlive(),
                    component1.getString(),
                    component != null ? component.getString() : null);
        }
    }

    private void dumpBlockEntityTickers(Writer pOutput) throws IOException {
        CsvOutput csvoutput = CsvOutput.builder().addColumn("x").addColumn("y").addColumn("z").addColumn("type").build(pOutput);

        for (TickingBlockEntity tickingblockentity : this.blockEntityTickers) {
            BlockPos blockpos = tickingblockentity.getPos();
            csvoutput.writeRow(blockpos.getX(), blockpos.getY(), blockpos.getZ(), tickingblockentity.getType());
        }
    }

    @VisibleForTesting
    public void clearBlockEvents(BoundingBox pBoundingBox) {
        this.blockEvents.removeIf(p_207568_ -> {
            return pBoundingBox.isInside(p_207568_.pos());
        });
    }

    public void blockUpdated(BlockPos pPos, Block pBlock) {
        if (!this.isDebug()) {
            this.updateNeighborsAt(pPos, pBlock);
        }
    }

    public float getShade(Direction pDirection, boolean pShade) {
        return 1.0F;
    }

    public Iterable<Entity> getAllEntities() {
        return this.getEntities().getAll();
    }

    public String toString() {
        return "ServerLevel[" + this.serverLevelData.getLevelName() + "]";
    }

    public boolean isFlat() {
        return this.server.getWorldData().worldGenSettings().isFlatWorld();
    }

    public long getSeed() {
        return this.server.getWorldData().worldGenSettings().seed();
    }

    @Nullable
    public EndDragonFight dragonFight() {
        return this.dragonFight;
    }

    public ServerLevel getLevel() {
        return this;
    }

    @VisibleForTesting
    public String getWatchdogStats() {
        return String.format(
                Locale.ROOT,
                "players: %s, entities: %s [%s], block_entities: %d [%s], block_ticks: %d, fluid_ticks: %d, chunk_source: %s",
                this.players.size(),
                this.entityManager.gatherStats(),
                getTypeCount(
                        this.entityManager.getEntityGetter().getAll(),
                        p_207585_ -> {
                            return Registry.ENTITY_TYPE.getKey(p_207585_.getType()).toString();
                        }),
                this.blockEntityTickers.size(),
                getTypeCount(this.blockEntityTickers, TickingBlockEntity::getType),
                this.getBlockTicks().count(),
                this.getFluidTicks().count(),
                this.gatherChunkSourceStats());
    }

    private static <T> String getTypeCount(Iterable<T> p_143302_, Function<T, String> p_143303_) {
        try {
            Object2IntOpenHashMap<String> object2intopenhashmap = new Object2IntOpenHashMap<>();

            for (T t : p_143302_) {
                String s = p_143303_.apply(t);
                object2intopenhashmap.addTo(s, 1);
            }

            return object2intopenhashmap.object2IntEntrySet().stream()
                    .sorted(Comparator.<Object2IntMap.Entry<String>, Integer>comparing(Object2IntMap.Entry::getIntValue).reversed())
                    .limit(5L)
                    .map(p_207570_ -> {
                        return (String) p_207570_.getKey() + ":" + p_207570_.getIntValue();
                    })
                    .collect(Collectors.joining(","));
        } catch (Exception exception) {
            return "";
        }
    }

    public static void makeObsidianPlatform(ServerLevel pServerLevel) {
        BlockPos blockpos = END_SPAWN_POINT;
        Int1088 i = blockpos.getX();
        int j = blockpos.getY() - 2;
        Int1088 k = blockpos.getZ();
        BlockPos.betweenClosed(WorldBounds.subtractBlockOffset(i, 2), j + 1, WorldBounds.subtractBlockOffset(k, 2), WorldBounds.addBlockOffset(i, 2), j + 3, WorldBounds.addBlockOffset(k, 2))
                .forEach(p_207578_ -> {
                    pServerLevel.setBlockAndUpdate(p_207578_, Blocks.AIR.defaultBlockState());
                });
        BlockPos.betweenClosed(WorldBounds.subtractBlockOffset(i, 2), j, WorldBounds.subtractBlockOffset(k, 2), WorldBounds.addBlockOffset(i, 2), j, WorldBounds.addBlockOffset(k, 2))
                .forEach(p_184101_ -> {
                    pServerLevel.setBlockAndUpdate(p_184101_, Blocks.OBSIDIAN.defaultBlockState());
                });
    }

    protected LevelEntityGetter<Entity> getEntities() {
        return this.entityManager.getEntityGetter();
    }

    public void addLegacyChunkEntities(Stream<Entity> pEntities) {
        this.entityManager.addLegacyChunkEntities(pEntities);
    }

    public void addWorldGenChunkEntities(Stream<Entity> pEntities) {
        this.entityManager.addWorldGenChunkEntities(pEntities);
    }

    public void startTickingChunk(LevelChunk pChunk) {
        pChunk.unpackTicks(this.getLevelData().getGameTime());
    }

    public void onStructureStartsAvailable(ChunkAccess pChunk) {
        this.server.execute(() -> {
            this.structureCheck.onStructureLoad(pChunk.getPos(), pChunk.getAllStarts());
        });
    }

    public void close() throws IOException {
        super.close();
        this.entityManager.close();
    }

    public String gatherChunkSourceStats() {
        return "Chunks[S] W: " + this.chunkSource.gatherStats() + " E: " + this.entityManager.gatherStats();
    }

    public boolean areEntitiesLoaded(ChunkPos p_143320_) {
        return this.entityManager.areEntitiesLoaded(p_143320_);
    }

    private boolean isPositionTickingWithEntitiesLoaded(ChunkPos p_184111_) {
        return this.areEntitiesLoaded(p_184111_) && this.chunkSource.isPositionTicking(p_184111_);
    }

    public boolean isPositionEntityTicking(BlockPos pPos) {
        return this.entityManager.canPositionTick(pPos) && this.chunkSource.chunkMap.getDistanceManager().inEntityTickingRange(new ChunkPos(pPos));
    }

    public boolean isNaturalSpawningAllowed(BlockPos pPos) {
        return this.entityManager.canPositionTick(pPos);
    }

    public boolean isNaturalSpawningAllowed(ChunkPos pChunkPos) {
        return this.entityManager.canPositionTick(pChunkPos);
    }

    final class EntityCallbacks implements LevelCallback<Entity> {
        public void onCreated(Entity p_143355_) {}

        public void onDestroyed(Entity p_143359_) {
            ServerLevel.this.getScoreboard().entityRemoved(p_143359_);
        }

        public void onTickingStart(Entity p_143363_) {
            ServerLevel.this.entityTickList.add(p_143363_);
        }

        public void onTickingEnd(Entity p_143367_) {
            ServerLevel.this.entityTickList.remove(p_143367_);
        }

        public void onTrackingStart(Entity p_143371_) {
            ServerLevel.this.getChunkSource().addEntity(p_143371_);
            if (p_143371_ instanceof ServerPlayer serverplayer) {
                ServerLevel.this.players.add(serverplayer);
                ServerLevel.this.updateSleepingPlayerList();
            }

            if (p_143371_ instanceof Mob mob) {
                if (ServerLevel.this.isUpdatingNavigations) {
                    String s = "onTrackingStart called during navigation iteration";
                    Util.logAndPauseIfInIde("onTrackingStart called during navigation iteration", new IllegalStateException("onTrackingStart called during navigation iteration"));
                }

                ServerLevel.this.navigatingMobs.add(mob);
            }

            if (p_143371_ instanceof EnderDragon enderdragon) {
                for (EnderDragonPart enderdragonpart : enderdragon.getSubEntities()) {
                    ServerLevel.this.dragonParts.put(enderdragonpart.getId(), enderdragonpart);
                }
            }

            p_143371_.updateDynamicGameEventListener(DynamicGameEventListener::add);
        }

        public void onTrackingEnd(Entity p_143375_) {
            ServerLevel.this.getChunkSource().removeEntity(p_143375_);
            if (p_143375_ instanceof ServerPlayer serverplayer) {
                ServerLevel.this.players.remove(serverplayer);
                ServerLevel.this.updateSleepingPlayerList();
            }

            if (p_143375_ instanceof Mob mob) {
                if (ServerLevel.this.isUpdatingNavigations) {
                    String s = "onTrackingStart called during navigation iteration";
                    Util.logAndPauseIfInIde("onTrackingStart called during navigation iteration", new IllegalStateException("onTrackingStart called during navigation iteration"));
                }

                ServerLevel.this.navigatingMobs.remove(mob);
            }

            if (p_143375_ instanceof EnderDragon enderdragon) {
                for (EnderDragonPart enderdragonpart : enderdragon.getSubEntities()) {
                    ServerLevel.this.dragonParts.remove(enderdragonpart.getId());
                }
            }

            p_143375_.updateDynamicGameEventListener(DynamicGameEventListener::remove);
        }

        public void onSectionChange(Entity p_215086_) {
            p_215086_.updateDynamicGameEventListener(DynamicGameEventListener::move);
        }
    }
}
