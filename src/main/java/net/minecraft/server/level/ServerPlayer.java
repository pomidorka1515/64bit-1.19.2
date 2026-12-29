package net.minecraft.server.level;

import com.google.common.collect.Lists;
import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Either;
import com.mojang.logging.LogUtils;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import javax.annotation.Nullable;
import net.minecraft.BlockUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.CrashReport;
import net.minecraft.CrashReportCategory;
import net.minecraft.ReportedException;
import net.minecraft.Util;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MessageSignature;
import net.minecraft.network.chat.OutgoingPlayerChatMessage;
import net.minecraft.network.chat.SignedMessageHeader;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddPlayerPacket;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetDataPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundHorseScreenOpenPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundMerchantOffersPacket;
import net.minecraft.network.protocol.game.ClientboundOpenBookPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatHeaderPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatEndPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatEnterPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerLookAtPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundResourcePackPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundServerDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.network.protocol.game.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.status.ServerStatus;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.TextFilter;
import net.minecraft.server.players.PlayerList;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.ServerRecipeBook;
import net.minecraft.stats.ServerStatsCounter;
import net.minecraft.stats.Stat;
import net.minecraft.stats.Stats;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Unit;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.EntityDamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.ProfilePublicKey;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerListener;
import net.minecraft.world.inventory.ContainerSynchronizer;
import net.minecraft.world.inventory.HorseInventoryMenu;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ComplexItem;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ServerItemCooldowns;
import net.minecraft.world.item.WrittenBookItem;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.portal.PortalInfo;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.ExactVec3;
import net.minecraft.world.phys.SectorAABB;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.Team;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.slf4j.Logger;

public class ServerPlayer extends Player {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int NEUTRAL_MOB_DEATH_NOTIFICATION_RADII_XZ = 32;
    private static final int NEUTRAL_MOB_DEATH_NOTIFICATION_RADII_Y = 10;
    public ServerGamePacketListenerImpl connection;
    public final MinecraftServer server;
    public final ServerPlayerGameMode gameMode;
    private final PlayerAdvancements advancements;
    private final ServerStatsCounter stats;
    private float lastRecordedHealthAndAbsorption = Float.MIN_VALUE;
    private int lastRecordedFoodLevel = Integer.MIN_VALUE;
    private int lastRecordedAirLevel = Integer.MIN_VALUE;
    private int lastRecordedArmor = Integer.MIN_VALUE;
    private int lastRecordedLevel = Integer.MIN_VALUE;
    private int lastRecordedExperience = Integer.MIN_VALUE;
    private float lastSentHealth = -1.0E8F;
    private int lastSentFood = -99999999;
    private boolean lastFoodSaturationZero = true;
    private int lastSentExp = -99999999;
    private int spawnInvulnerableTime = 60;
    private ChatVisiblity chatVisibility = ChatVisiblity.FULL;
    private boolean canChatColor = true;
    private long lastActionTime = Util.getMillis();
    @Nullable private Entity camera;
    private boolean isChangingDimension;
    private boolean seenCredits;
    private final ServerRecipeBook recipeBook = new ServerRecipeBook();
    @Nullable private Vec3 levitationStartPos;
    private int levitationStartTime;
    private boolean disconnected;
    @Nullable private Vec3 startingToFallPosition;
    @Nullable private Vec3 enteredNetherPosition;
    @Nullable private Vec3 enteredLavaOnVehiclePosition;
    private SectionPos lastSectionPos = SectionPos.of(0, 0, 0);
    private ResourceKey<Level> respawnDimension = Level.OVERWORLD;
    @Nullable private BlockPos respawnPosition;
    private boolean respawnForced;
    private float respawnAngle;
    private final TextFilter textFilter;
    private boolean textFilteringEnabled;
    private boolean allowsListing = true;
    private final ContainerSynchronizer containerSynchronizer =
            new ContainerSynchronizer() {
                public void sendInitialData(AbstractContainerMenu p_143448_, NonNullList<ItemStack> p_143449_, ItemStack p_143450_, int[] p_143451_) {
                    ServerPlayer.this.connection.send(new ClientboundContainerSetContentPacket(p_143448_.containerId, p_143448_.incrementStateId(), p_143449_, p_143450_));

                    for (int i = 0; i < p_143451_.length; ++i) {
                        this.broadcastDataValue(p_143448_, i, p_143451_[i]);
                    }
                }

                public void sendSlotChange(AbstractContainerMenu p_143441_, int p_143442_, ItemStack p_143443_) {
                    ServerPlayer.this.connection.send(new ClientboundContainerSetSlotPacket(p_143441_.containerId, p_143441_.incrementStateId(), p_143442_, p_143443_));
                }

                public void sendCarriedChange(AbstractContainerMenu p_143445_, ItemStack p_143446_) {
                    ServerPlayer.this.connection.send(new ClientboundContainerSetSlotPacket(-1, p_143445_.incrementStateId(), -1, p_143446_));
                }

                public void sendDataChange(AbstractContainerMenu p_143437_, int p_143438_, int p_143439_) {
                    this.broadcastDataValue(p_143437_, p_143438_, p_143439_);
                }

                private void broadcastDataValue(AbstractContainerMenu p_143455_, int p_143456_, int p_143457_) {
                    ServerPlayer.this.connection.send(new ClientboundContainerSetDataPacket(p_143455_.containerId, p_143456_, p_143457_));
                }
            };
    private final ContainerListener containerListener =
            new ContainerListener() {
                public void slotChanged(AbstractContainerMenu p_143466_, int p_143467_, ItemStack p_143468_) {
                    Slot slot = p_143466_.getSlot(p_143467_);
                    if (!(slot instanceof ResultSlot)) {
                        if (slot.container == ServerPlayer.this.getInventory()) {
                            CriteriaTriggers.INVENTORY_CHANGED.trigger(ServerPlayer.this, ServerPlayer.this.getInventory(), p_143468_);
                        }
                    }
                }

                public void dataChanged(AbstractContainerMenu p_143462_, int p_143463_, int p_143464_) {}
            };
    private int containerCounter;
    public int latency;
    public boolean wonGame;

    public ServerPlayer(MinecraftServer pServer, ServerLevel pLevel, GameProfile pProfile, @Nullable ProfilePublicKey pProfilePublicKey) {
        super(pLevel, pLevel.getSharedSpawnPos(), pLevel.getSharedSpawnAngle(), pProfile, pProfilePublicKey);
        this.textFilter = pServer.createTextFilterForPlayer(this);
        this.gameMode = pServer.createGameModeForPlayer(this);
        this.server = pServer;
        this.stats = pServer.getPlayerList().getPlayerStats(this);
        this.advancements = pServer.getPlayerList().getPlayerAdvancements(this);
        this.maxUpStep = 1.0F;
        this.fudgeSpawnLocation(pLevel);
    }

    private void fudgeSpawnLocation(ServerLevel pLevel) {
        BlockPos blockpos = pLevel.getSharedSpawnPos();
        if (pLevel.dimensionType().hasSkyLight() && pLevel.getServer().getWorldData().getGameType() != GameType.ADVENTURE) {
            int i = Math.max(0, this.server.getSpawnRadius(pLevel));
            int j = Mth.floor(pLevel.getWorldBorder().getDistanceToBorder(SectorVec3.fromBlockAndFraction(blockpos.getX(), 0.0D, blockpos.getY(), blockpos.getZ(), 0.0D)));
            if (j < i) {
                i = j;
            }

            if (j <= 1) {
                i = 1;
            }

            long k = (long) (i * 2 + 1);
            long l = k * k;
            int i1 = l > 2147483647L ? Integer.MAX_VALUE : (int) l;
            int j1 = this.getCoprime(i1);
            int k1 = RandomSource.create().nextInt(i1);

            for (int l1 = 0; l1 < i1; ++l1) {
                int i2 = (k1 + j1 * l1) % i1;
                int j2 = i2 % (i * 2 + 1);
                int k2 = i2 / (i * 2 + 1);
                BlockPos blockpos1 =
                        PlayerRespawnLogic.getOverworldRespawnPos(
                                pLevel, WorldBounds.addBlockOffset(blockpos.getX(), (long) j2 - i), WorldBounds.addBlockOffset(blockpos.getZ(), (long) k2 - i));
                if (blockpos1 != null) {
                    this.moveTo(blockpos1, 0.0F, 0.0F);
                    if (pLevel.noCollision(this)) {
                        break;
                    }
                }
            }
        } else {
            this.moveTo(blockpos, 0.0F, 0.0F);

            while (!pLevel.noCollision(this) && this.getY() < (double) (pLevel.getMaxBuildHeight() - 1)) {
                this.applyExactPosition(this.sectorPosition().withY(this.getY() + 1.0D));
            }
        }
    }

    private int getCoprime(int p_9238_) {
        return p_9238_ <= 16 ? p_9238_ - 1 : 17;
    }

    private static SectorVec3 readNetherEntryPosition(CompoundTag tag) {
        if (!tag.contains("SubX", 6) || !tag.contains("y", 6) || !tag.contains("SubZ", 6)) {
            throw new IllegalArgumentException("Invalid enteredNetherPosition fractions or height");
        }
        double subX = tag.getDouble("SubX");
        double subZ = tag.getDouble("SubZ");
        double y = tag.getDouble("y");
        if (!(subX >= 0.0D && subX < 1.0D) || !(subZ >= 0.0D && subZ < 1.0D) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Invalid enteredNetherPosition fractions or height");
        }
        return SectorVec3.fromBlockAndFraction(NbtUtils.readInt1088(tag, "x"), subX, y, NbtUtils.readInt1088(tag, "z"), subZ);
    }

    private static CompoundTag writeNetherEntryPosition(SectorVec3 position) {
        CompoundTag tag = new CompoundTag();
        NbtUtils.writeInt1088(tag, "x", position.blockX());
        tag.putDouble("y", position.y());
        NbtUtils.writeInt1088(tag, "z", position.blockZ());
        tag.putDouble("SubX", position.subX());
        tag.putDouble("SubZ", position.subZ());
        return tag;
    }

    public void readAdditionalSaveData(CompoundTag pCompound) {
        super.readAdditionalSaveData(pCompound);
        if (pCompound.contains("enteredNetherPosition")) {
            this.enteredNetherPosition = new ExactVec3(readNetherEntryPosition(pCompound.getCompound("enteredNetherPosition")));
        }

        this.seenCredits = pCompound.getBoolean("seenCredits");
        if (pCompound.contains("recipeBook", 10)) {
            this.recipeBook.fromNbt(pCompound.getCompound("recipeBook"), this.server.getRecipeManager());
        }

        if (this.isSleeping()) {
            this.stopSleeping();
        }

        if (pCompound.contains("SpawnX") || pCompound.contains("SpawnY") || pCompound.contains("SpawnZ") || pCompound.contains("SpawnXHi") || pCompound.contains("SpawnZHi")) {
            if (!pCompound.contains("SpawnY", 3)) {
                throw new IllegalArgumentException("Missing or invalid player SpawnY");
            }
            this.respawnPosition = new BlockPos(NbtUtils.readInt1088(pCompound, "SpawnX"), pCompound.getInt("SpawnY"), NbtUtils.readInt1088(pCompound, "SpawnZ"));
            this.respawnForced = pCompound.getBoolean("SpawnForced");
            this.respawnAngle = pCompound.getFloat("SpawnAngle");
            if (pCompound.contains("SpawnDimension")) {
                this.respawnDimension = Level.RESOURCE_KEY_CODEC.parse(NbtOps.INSTANCE, pCompound.get("SpawnDimension")).resultOrPartial(LOGGER::error).orElse(Level.OVERWORLD);
            }
        }
    }

    public void addAdditionalSaveData(CompoundTag pCompound) {
        super.addAdditionalSaveData(pCompound);
        this.storeGameTypes(pCompound);
        pCompound.putBoolean("seenCredits", this.seenCredits);
        if (this.enteredNetherPosition != null) {
            pCompound.put("enteredNetherPosition", writeNetherEntryPosition(this.enteredNetherPosition.exactPosition()));
        }

        Entity entity1 = this.getRootVehicle();
        Entity entity = this.getVehicle();
        if (entity != null && entity1 != this && entity1.hasExactlyOnePlayerPassenger()) {
            CompoundTag compoundtag1 = new CompoundTag();
            CompoundTag compoundtag2 = new CompoundTag();
            entity1.save(compoundtag2);
            compoundtag1.putUUID("Attach", entity.getUUID());
            compoundtag1.put("Entity", compoundtag2);
            pCompound.put("RootVehicle", compoundtag1);
        }

        pCompound.put("recipeBook", this.recipeBook.toNbt());
        pCompound.putString("Dimension", this.level.dimension().location().toString());
        if (this.respawnPosition != null) {
            NbtUtils.writeInt1088(pCompound, "SpawnX", this.respawnPosition.getX());
            pCompound.putInt("SpawnY", this.respawnPosition.getY());
            NbtUtils.writeInt1088(pCompound, "SpawnZ", this.respawnPosition.getZ());
            pCompound.putBoolean("SpawnForced", this.respawnForced);
            pCompound.putFloat("SpawnAngle", this.respawnAngle);
            ResourceLocation.CODEC
                    .encodeStart(NbtOps.INSTANCE, this.respawnDimension.location())
                    .resultOrPartial(LOGGER::error)
                    .ifPresent(p_9134_ -> {
                        pCompound.put("SpawnDimension", p_9134_);
                    });
        }
    }

    public void setExperiencePoints(int pExperiencePoints) {
        float f = (float) this.getXpNeededForNextLevel();
        float f1 = (f - 1.0F) / f;
        this.experienceProgress = Mth.clamp((float) pExperiencePoints / f, 0.0F, f1);
        this.lastSentExp = -1;
    }

    public void setExperienceLevels(int pLevel) {
        this.experienceLevel = pLevel;
        this.lastSentExp = -1;
    }

    public void giveExperienceLevels(int pLevels) {
        super.giveExperienceLevels(pLevels);
        this.lastSentExp = -1;
    }

    public void onEnchantmentPerformed(ItemStack pEnchantedItem, int pCost) {
        super.onEnchantmentPerformed(pEnchantedItem, pCost);
        this.lastSentExp = -1;
    }

    private void initMenu(AbstractContainerMenu pMenu) {
        pMenu.addSlotListener(this.containerListener);
        pMenu.setSynchronizer(this.containerSynchronizer);
    }

    public void initInventoryMenu() {
        this.initMenu(this.inventoryMenu);
    }

    public void onEnterCombat() {
        super.onEnterCombat();
        this.connection.send(new ClientboundPlayerCombatEnterPacket());
    }

    public void onLeaveCombat() {
        super.onLeaveCombat();
        this.connection.send(new ClientboundPlayerCombatEndPacket(this.getCombatTracker()));
    }

    protected void onInsideBlock(BlockState pState) {
        CriteriaTriggers.ENTER_BLOCK.trigger(this, pState);
    }

    protected ItemCooldowns createItemCooldowns() {
        return new ServerItemCooldowns(this);
    }

    public void tick() {
        this.gameMode.tick();
        --this.spawnInvulnerableTime;
        if (this.invulnerableTime > 0) {
            --this.invulnerableTime;
        }

        this.containerMenu.broadcastChanges();
        if (!this.level.isClientSide && !this.containerMenu.stillValid(this)) {
            this.closeContainer();
            this.containerMenu = this.inventoryMenu;
        }

        Entity entity = this.getCamera();
        if (entity != this) {
            if (entity.isAlive()) {
                this.absMoveTo(entity.sectorPosition(), entity.getYRot(), entity.getXRot());
                this.getLevel().getChunkSource().move(this);
                if (this.wantsToStopRiding()) {
                    this.setCamera(this);
                }
            } else {
                this.setCamera(this);
            }
        }

        CriteriaTriggers.TICK.trigger(this);
        if (this.levitationStartPos != null) {
            CriteriaTriggers.LEVITATION.trigger(this, this.levitationStartPos, this.tickCount - this.levitationStartTime);
        }

        this.trackStartFallingPosition();
        this.trackEnteredOrExitedLavaOnVehicle();
        this.advancements.flushDirty(this);
    }

    public void doTick() {
        try {
            if (!this.isSpectator() || !this.touchingUnloadedChunk()) {
                super.tick();
            }

            for (int i = 0; i < this.getInventory().getContainerSize(); ++i) {
                ItemStack itemstack = this.getInventory().getItem(i);
                if (itemstack.getItem().isComplex()) {
                    Packet<?> packet = ((ComplexItem) itemstack.getItem()).getUpdatePacket(itemstack, this.level, this);
                    if (packet != null) {
                        this.connection.send(packet);
                    }
                }
            }

            if (this.getHealth() != this.lastSentHealth || this.lastSentFood != this.foodData.getFoodLevel() || this.foodData.getSaturationLevel() == 0.0F != this.lastFoodSaturationZero) {
                this.connection.send(new ClientboundSetHealthPacket(this.getHealth(), this.foodData.getFoodLevel(), this.foodData.getSaturationLevel()));
                this.lastSentHealth = this.getHealth();
                this.lastSentFood = this.foodData.getFoodLevel();
                this.lastFoodSaturationZero = this.foodData.getSaturationLevel() == 0.0F;
            }

            if (this.getHealth() + this.getAbsorptionAmount() != this.lastRecordedHealthAndAbsorption) {
                this.lastRecordedHealthAndAbsorption = this.getHealth() + this.getAbsorptionAmount();
                this.updateScoreForCriteria(ObjectiveCriteria.HEALTH, Mth.ceil(this.lastRecordedHealthAndAbsorption));
            }

            if (this.foodData.getFoodLevel() != this.lastRecordedFoodLevel) {
                this.lastRecordedFoodLevel = this.foodData.getFoodLevel();
                this.updateScoreForCriteria(ObjectiveCriteria.FOOD, Mth.ceil((float) this.lastRecordedFoodLevel));
            }

            if (this.getAirSupply() != this.lastRecordedAirLevel) {
                this.lastRecordedAirLevel = this.getAirSupply();
                this.updateScoreForCriteria(ObjectiveCriteria.AIR, Mth.ceil((float) this.lastRecordedAirLevel));
            }

            if (this.getArmorValue() != this.lastRecordedArmor) {
                this.lastRecordedArmor = this.getArmorValue();
                this.updateScoreForCriteria(ObjectiveCriteria.ARMOR, Mth.ceil((float) this.lastRecordedArmor));
            }

            if (this.totalExperience != this.lastRecordedExperience) {
                this.lastRecordedExperience = this.totalExperience;
                this.updateScoreForCriteria(ObjectiveCriteria.EXPERIENCE, Mth.ceil((float) this.lastRecordedExperience));
            }

            if (this.experienceLevel != this.lastRecordedLevel) {
                this.lastRecordedLevel = this.experienceLevel;
                this.updateScoreForCriteria(ObjectiveCriteria.LEVEL, Mth.ceil((float) this.lastRecordedLevel));
            }

            if (this.totalExperience != this.lastSentExp) {
                this.lastSentExp = this.totalExperience;
                this.connection.send(new ClientboundSetExperiencePacket(this.experienceProgress, this.totalExperience, this.experienceLevel));
            }

            if (this.tickCount % 20 == 0) {
                CriteriaTriggers.LOCATION.trigger(this);
            }

        } catch (Throwable throwable) {
            CrashReport crashreport = CrashReport.forThrowable(throwable, "Ticking player");
            CrashReportCategory crashreportcategory = crashreport.addCategory("Player being ticked");
            this.fillCrashReportCategory(crashreportcategory);
            throw new ReportedException(crashreport);
        }
    }

    public void resetFallDistance() {
        if (this.getHealth() > 0.0F && this.startingToFallPosition != null) {
            CriteriaTriggers.FALL_FROM_HEIGHT.trigger(this, this.startingToFallPosition);
        }

        this.startingToFallPosition = null;
        super.resetFallDistance();
    }

    public void trackStartFallingPosition() {
        if (this.fallDistance > 0.0F && this.startingToFallPosition == null) {
            this.startingToFallPosition = this.exactPositionVector();
        }
    }

    public void trackEnteredOrExitedLavaOnVehicle() {
        if (this.getVehicle() != null && this.getVehicle().isInLava()) {
            if (this.enteredLavaOnVehiclePosition == null) {
                this.enteredLavaOnVehiclePosition = this.exactPositionVector();
            } else {
                CriteriaTriggers.RIDE_ENTITY_IN_LAVA_TRIGGER.trigger(this, this.enteredLavaOnVehiclePosition);
            }
        }

        if (this.enteredLavaOnVehiclePosition != null && (this.getVehicle() == null || !this.getVehicle().isInLava())) {
            this.enteredLavaOnVehiclePosition = null;
        }
    }

    private void updateScoreForCriteria(ObjectiveCriteria pCriteria, int pPoints) {
        this.getScoreboard()
                .forAllObjectives(
                        pCriteria,
                        this.getScoreboardName(),
                        p_9178_ -> {
                            p_9178_.setScore(pPoints);
                        });
    }

    public void die(DamageSource pCause) {
        this.gameEvent(GameEvent.ENTITY_DIE);
        boolean flag = this.level.getGameRules().getBoolean(GameRules.RULE_SHOWDEATHMESSAGES);
        if (flag) {
            Component component = this.getCombatTracker().getDeathMessage();
            this.connection.send(
                    new ClientboundPlayerCombatKillPacket(this.getCombatTracker(), component),
                    PacketSendListener.exceptionallySend(() -> {
                        int i = 256;
                        String s = component.getString(256);
                        Component component1 = Component.translatable("death.attack.message_too_long", Component.literal(s).withStyle(ChatFormatting.YELLOW));
                        Component component2 =
                                Component.translatable("death.attack.even_more_magic", this.getDisplayName())
                                        .withStyle(p_143420_ -> {
                                            return p_143420_.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, component1));
                                        });
                        return new ClientboundPlayerCombatKillPacket(this.getCombatTracker(), component2);
                    }));
            Team team = this.getTeam();
            if (team != null && team.getDeathMessageVisibility() != Team.Visibility.ALWAYS) {
                if (team.getDeathMessageVisibility() == Team.Visibility.HIDE_FOR_OTHER_TEAMS) {
                    this.server.getPlayerList().broadcastSystemToTeam(this, component);
                } else if (team.getDeathMessageVisibility() == Team.Visibility.HIDE_FOR_OWN_TEAM) {
                    this.server.getPlayerList().broadcastSystemToAllExceptTeam(this, component);
                }
            } else {
                this.server.getPlayerList().broadcastSystemMessage(component, false);
            }
        } else {
            this.connection.send(new ClientboundPlayerCombatKillPacket(this.getCombatTracker(), CommonComponents.EMPTY));
        }

        this.removeEntitiesOnShoulder();
        if (this.level.getGameRules().getBoolean(GameRules.RULE_FORGIVE_DEAD_PLAYERS)) {
            this.tellNeutralMobsThatIDied();
        }

        if (!this.isSpectator()) {
            this.dropAllDeathLoot(pCause);
        }

        this.getScoreboard().forAllObjectives(ObjectiveCriteria.DEATH_COUNT, this.getScoreboardName(), Score::increment);
        LivingEntity livingentity = this.getKillCredit();
        if (livingentity != null) {
            this.awardStat(Stats.ENTITY_KILLED_BY.get(livingentity.getType()));
            livingentity.awardKillScore(this, this.deathScore, pCause);
            this.createWitherRose(livingentity);
        }

        this.level.broadcastEntityEvent(this, (byte) 3);
        this.awardStat(Stats.DEATHS);
        this.resetStat(Stats.CUSTOM.get(Stats.TIME_SINCE_DEATH));
        this.resetStat(Stats.CUSTOM.get(Stats.TIME_SINCE_REST));
        this.clearFire();
        this.setTicksFrozen(0);
        this.setSharedFlagOnFire(false);
        this.getCombatTracker().recheckStatus();
        this.setLastDeathLocation(Optional.of(GlobalPos.of(this.level.dimension(), this.blockPosition())));
    }

    private void tellNeutralMobsThatIDied() {
        AABB aabb = (new AABB(this.blockPosition())).inflate(32.0D, 10.0D, 32.0D);
        this.level.getEntitiesOfClass(Mob.class, aabb, EntitySelector.NO_SPECTATORS).stream()
                .filter(p_9188_ -> {
                    return p_9188_ instanceof NeutralMob;
                })
                .forEach(p_9057_ -> {
                    ((NeutralMob) p_9057_).playerDied(this);
                });
    }

    public void awardKillScore(Entity pKilled, int pScoreValue, DamageSource pDamageSource) {
        if (pKilled != this) {
            super.awardKillScore(pKilled, pScoreValue, pDamageSource);
            this.increaseScore(pScoreValue);
            String s = this.getScoreboardName();
            String s1 = pKilled.getScoreboardName();
            this.getScoreboard().forAllObjectives(ObjectiveCriteria.KILL_COUNT_ALL, s, Score::increment);
            if (pKilled instanceof Player) {
                this.awardStat(Stats.PLAYER_KILLS);
                this.getScoreboard().forAllObjectives(ObjectiveCriteria.KILL_COUNT_PLAYERS, s, Score::increment);
            } else {
                this.awardStat(Stats.MOB_KILLS);
            }

            this.handleTeamKill(s, s1, ObjectiveCriteria.TEAM_KILL);
            this.handleTeamKill(s1, s, ObjectiveCriteria.KILLED_BY_TEAM);
            CriteriaTriggers.PLAYER_KILLED_ENTITY.trigger(this, pKilled, pDamageSource);
        }
    }

    private void handleTeamKill(String p_9125_, String p_9126_, ObjectiveCriteria[] p_9127_) {
        PlayerTeam playerteam = this.getScoreboard().getPlayersTeam(p_9126_);
        if (playerteam != null) {
            int i = playerteam.getColor().getId();
            if (i >= 0 && i < p_9127_.length) {
                this.getScoreboard().forAllObjectives(p_9127_[i], p_9125_, Score::increment);
            }
        }
    }

    public boolean hurt(DamageSource pSource, float pAmount) {
        if (this.isInvulnerableTo(pSource)) {
            return false;
        } else {
            boolean flag = this.server.isDedicatedServer() && this.isPvpAllowed() && "fall".equals(pSource.msgId);
            if (!flag && this.spawnInvulnerableTime > 0 && pSource != DamageSource.OUT_OF_WORLD) {
                return false;
            } else {
                if (pSource instanceof EntityDamageSource) {
                    Entity entity = pSource.getEntity();
                    if (entity instanceof Player && !this.canHarmPlayer((Player) entity)) {
                        return false;
                    }

                    if (entity instanceof AbstractArrow) {
                        AbstractArrow abstractarrow = (AbstractArrow) entity;
                        Entity entity1 = abstractarrow.getOwner();
                        if (entity1 instanceof Player && !this.canHarmPlayer((Player) entity1)) {
                            return false;
                        }
                    }
                }

                return super.hurt(pSource, pAmount);
            }
        }
    }

    public boolean canHarmPlayer(Player pOther) {
        return !this.isPvpAllowed() ? false : super.canHarmPlayer(pOther);
    }

    private boolean isPvpAllowed() {
        return this.server.isPvpAllowed();
    }

    @Nullable
    protected PortalInfo findDimensionEntryPoint(ServerLevel pDestination) {
        PortalInfo portalinfo = super.findDimensionEntryPoint(pDestination);
        if (portalinfo != null && this.level.dimension() == Level.OVERWORLD && pDestination.dimension() == Level.END) {
            SectorVec3 vec3 = portalinfo.exactPos.add(0.0D, -1.0D, 0.0D);
            return new PortalInfo(vec3, Vec3.ZERO, 90.0F, 0.0F);
        } else {
            return portalinfo;
        }
    }

    @Nullable
    public Entity changeDimension(ServerLevel pServer) {
        this.isChangingDimension = true;
        ServerLevel serverlevel = this.getLevel();
        ResourceKey<Level> resourcekey = serverlevel.dimension();
        if (resourcekey == Level.END && pServer.dimension() == Level.OVERWORLD) {
            this.unRide();
            this.getLevel().removePlayerImmediately(this, Entity.RemovalReason.CHANGED_DIMENSION);
            if (!this.wonGame) {
                this.wonGame = true;
                this.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.WIN_GAME, this.seenCredits ? 0.0F : 1.0F));
                this.seenCredits = true;
            }

            return this;
        } else {
            LevelData leveldata = pServer.getLevelData();
            this.connection.send(
                    new ClientboundRespawnPacket(
                            pServer.dimensionTypeId(),
                            pServer.dimension(),
                            BiomeManager.obfuscateSeed(pServer.getSeed()),
                            this.gameMode.getGameModeForPlayer(),
                            this.gameMode.getPreviousGameModeForPlayer(),
                            pServer.isDebug(),
                            pServer.isFlat(),
                            true,
                            this.getLastDeathLocation()));
            this.connection.send(new ClientboundChangeDifficultyPacket(leveldata.getDifficulty(), leveldata.isDifficultyLocked()));
            PlayerList playerlist = this.server.getPlayerList();
            playerlist.sendPlayerPermissionLevel(this);
            serverlevel.removePlayerImmediately(this, Entity.RemovalReason.CHANGED_DIMENSION);
            this.unsetRemoved();
            PortalInfo portalinfo = this.findDimensionEntryPoint(pServer);
            if (portalinfo != null) {
                serverlevel.getProfiler().push("moving");
                if (resourcekey == Level.OVERWORLD && pServer.dimension() == Level.NETHER) {
                    this.enteredNetherPosition = this.exactPositionVector();
                } else if (pServer.dimension() == Level.END) {
                    this.createEndPlatform(pServer, portalinfo.exactPos.blockPosition());
                }

                serverlevel.getProfiler().pop();
                serverlevel.getProfiler().push("placing");
                this.setLevel(pServer);
                pServer.addDuringPortalTeleport(this);
                this.setRot(portalinfo.yRot, portalinfo.xRot);
                this.moveTo(portalinfo.exactPos, portalinfo.yRot, portalinfo.xRot);
                serverlevel.getProfiler().pop();
                this.triggerDimensionChangeTriggers(serverlevel);
                this.connection.send(new ClientboundPlayerAbilitiesPacket(this.getAbilities()));
                playerlist.sendLevelInfo(this, pServer);
                playerlist.sendAllPlayerInfo(this);

                for (MobEffectInstance mobeffectinstance : this.getActiveEffects()) {
                    this.connection.send(new ClientboundUpdateMobEffectPacket(this.getId(), mobeffectinstance));
                }

                this.connection.send(new ClientboundLevelEventPacket(1032, BlockPos.ZERO, 0, false));
                this.lastSentExp = -1;
                this.lastSentHealth = -1.0F;
                this.lastSentFood = -1;
            }

            return this;
        }
    }

    private void createEndPlatform(ServerLevel pLevel, BlockPos pPos) {
        BlockPos.MutableBlockPos blockpos$mutableblockpos = pPos.mutable();

        for (int i = -2; i <= 2; ++i) {
            for (int j = -2; j <= 2; ++j) {
                for (int k = -1; k < 3; ++k) {
                    BlockState blockstate = k == -1 ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.AIR.defaultBlockState();
                    pLevel.setBlockAndUpdate(blockpos$mutableblockpos.set(pPos).move(j, k, i), blockstate);
                }
            }
        }
    }

    protected Optional<BlockUtil.FoundRectangle> getExitPortal(ServerLevel pDestination, BlockPos pFindFrom, boolean pIsToNether, WorldBorder pWorldBorder) {
        Optional<BlockUtil.FoundRectangle> optional = super.getExitPortal(pDestination, pFindFrom, pIsToNether, pWorldBorder);
        if (optional.isPresent()) {
            return optional;
        } else {
            Direction.Axis direction$axis = this.level.getBlockState(this.portalEntrancePos).getOptionalValue(NetherPortalBlock.AXIS).orElse(Direction.Axis.X);
            Optional<BlockUtil.FoundRectangle> optional1 = pDestination.getPortalForcer().createPortal(pFindFrom, direction$axis);
            if (!optional1.isPresent()) {
                LOGGER.error("Unable to create a portal, likely target out of worldborder");
            }

            return optional1;
        }
    }

    private void triggerDimensionChangeTriggers(ServerLevel pLevel) {
        ResourceKey<Level> resourcekey = pLevel.dimension();
        ResourceKey<Level> resourcekey1 = this.level.dimension();
        CriteriaTriggers.CHANGED_DIMENSION.trigger(this, resourcekey, resourcekey1);
        if (resourcekey == Level.NETHER && resourcekey1 == Level.OVERWORLD && this.enteredNetherPosition != null) {
            CriteriaTriggers.NETHER_TRAVEL.trigger(this, this.enteredNetherPosition);
        }

        if (resourcekey1 != Level.NETHER) {
            this.enteredNetherPosition = null;
        }
    }

    public boolean broadcastToPlayer(ServerPlayer pPlayer) {
        if (pPlayer.isSpectator()) {
            return this.getCamera() == this;
        } else {
            return this.isSpectator() ? false : super.broadcastToPlayer(pPlayer);
        }
    }

    public void take(Entity pEntity, int pQuantity) {
        super.take(pEntity, pQuantity);
        this.containerMenu.broadcastChanges();
    }

    public Either<Player.BedSleepingProblem, Unit> startSleepInBed(BlockPos pAt) {
        Direction direction = this.level.getBlockState(pAt).getValue(HorizontalDirectionalBlock.FACING);
        if (!this.isSleeping() && this.isAlive()) {
            if (!this.level.dimensionType().natural()) {
                return Either.left(Player.BedSleepingProblem.NOT_POSSIBLE_HERE);
            } else if (!this.bedInRange(pAt, direction)) {
                return Either.left(Player.BedSleepingProblem.TOO_FAR_AWAY);
            } else if (this.bedBlocked(pAt, direction)) {
                return Either.left(Player.BedSleepingProblem.OBSTRUCTED);
            } else {
                this.setRespawnPosition(this.level.dimension(), pAt, this.getYRot(), false, true);
                if (this.level.isDay()) {
                    return Either.left(Player.BedSleepingProblem.NOT_POSSIBLE_NOW);
                } else {
                    if (!this.isCreative()) {
                        double d0 = 8.0D;
                        double d1 = 5.0D;
                        SectorVec3 center = SectorVec3.fromBlockAndFraction(pAt.getX(), 0.5D, pAt.getY() - 5.0D, pAt.getZ(), 0.5D);
                        List<Monster> list =
                                this.level.getEntitiesOfClass(
                                        Monster.class,
                                        AABB.fromSectorBounds(SectorAABB.around(center, 16.0D, 10.0D)),
                                        p_9062_ -> {
                                            return p_9062_.isPreventingPlayerRest(this);
                                        });
                        if (!list.isEmpty()) {
                            return Either.left(Player.BedSleepingProblem.NOT_SAFE);
                        }
                    }

                    Either<Player.BedSleepingProblem, Unit> either =
                            super.startSleepInBed(pAt)
                                    .ifRight(p_9029_ -> {
                                        this.awardStat(Stats.SLEEP_IN_BED);
                                        CriteriaTriggers.SLEPT_IN_BED.trigger(this);
                                    });
                    if (!this.getLevel().canSleepThroughNights()) {
                        this.displayClientMessage(Component.translatable("sleep.not_possible"), true);
                    }

                    ((ServerLevel) this.level).updateSleepingPlayerList();
                    return either;
                }
            }
        } else {
            return Either.left(Player.BedSleepingProblem.OTHER_PROBLEM);
        }
    }

    public void startSleeping(BlockPos pPos) {
        this.resetStat(Stats.CUSTOM.get(Stats.TIME_SINCE_REST));
        super.startSleeping(pPos);
    }

    private boolean bedInRange(BlockPos pPos, Direction pDirection) {
        return this.isReachableBedBlock(pPos) || this.isReachableBedBlock(pPos.relative(pDirection.getOpposite()));
    }

    private boolean isReachableBedBlock(BlockPos pPos) {
        Vec3 delta = this.sectorPosition().relativeTo(SectorVec3.fromBlockAndFraction(pPos.getX(), 0.5D, pPos.getY(), pPos.getZ(), 0.5D));
        return Math.abs(delta.x) <= 3.0D && Math.abs(delta.y) <= 2.0D && Math.abs(delta.z) <= 3.0D;
    }

    private boolean bedBlocked(BlockPos pPos, Direction pDirection) {
        BlockPos blockpos = pPos.above();
        return !this.freeAt(blockpos) || !this.freeAt(blockpos.relative(pDirection.getOpposite()));
    }

    public void stopSleepInBed(boolean pWakeImmediately, boolean pUpdateLevelForSleepingPlayers) {
        if (this.isSleeping()) {
            this.getLevel().getChunkSource().broadcastAndSend(this, new ClientboundAnimatePacket(this, 2));
        }

        super.stopSleepInBed(pWakeImmediately, pUpdateLevelForSleepingPlayers);
        if (this.connection != null) {
            this.connection.teleportExact(this.sectorPosition(), this.getYRot(), this.getXRot());
        }
    }

    public boolean startRiding(Entity pEntity, boolean pForce) {
        Entity entity = this.getVehicle();
        if (!super.startRiding(pEntity, pForce)) {
            return false;
        } else {
            Entity entity1 = this.getVehicle();
            if (entity1 != entity && this.connection != null) {
                this.connection.teleportExact(this.sectorPosition(), this.getYRot(), this.getXRot());
            }

            return true;
        }
    }

    public void stopRiding() {
        Entity entity = this.getVehicle();
        super.stopRiding();
        Entity entity1 = this.getVehicle();
        if (entity1 != entity && this.connection != null) {
            this.connection.teleportExact(this.sectorPosition(), this.getYRot(), this.getXRot(), Collections.emptySet(), true);
        }
    }

    public void dismountTo(double pX, double pY, double pZ) {
        this.removeVehicle();
        if (this.connection != null) {
            this.connection.dismount(pX, pY, pZ, this.getYRot(), this.getXRot());
        }
    }

    /** Exact dismount path: no lossy global-double reconstruction ever reaches the client. */
    public void dismountToExact(SectorVec3 position) {
        this.removeVehicle();
        if (this.connection != null) {
            this.connection.teleportExact(position, this.getYRot(), this.getXRot());
        }
    }

    public boolean isInvulnerableTo(DamageSource pSource) {
        return super.isInvulnerableTo(pSource) || this.isChangingDimension() || this.getAbilities().invulnerable && pSource == DamageSource.WITHER;
    }

    protected void checkFallDamage(double pY, boolean pOnGround, BlockState pState, BlockPos pPos) {}

    protected void onChangedBlock(BlockPos pPos) {
        if (!this.isSpectator()) {
            super.onChangedBlock(pPos);
        }
    }

    public void doCheckFallDamage(double pY, boolean pOnGround) {
        if (!this.touchingUnloadedChunk()) {
            BlockPos blockpos = this.getOnPosLegacy();
            super.checkFallDamage(pY, pOnGround, this.level.getBlockState(blockpos), blockpos);
        }
    }

    public void openTextEdit(SignBlockEntity pSignBlockEntity) {
        pSignBlockEntity.setAllowedPlayerEditor(this.getUUID());
        this.connection.send(new ClientboundBlockUpdatePacket(this.level, pSignBlockEntity.getBlockPos()));
        this.connection.send(new ClientboundOpenSignEditorPacket(pSignBlockEntity.getBlockPos()));
    }

    private void nextContainerCounter() {
        this.containerCounter = this.containerCounter % 100 + 1;
    }

    public OptionalInt openMenu(@Nullable MenuProvider pMenu) {
        if (pMenu == null) {
            return OptionalInt.empty();
        } else {
            if (this.containerMenu != this.inventoryMenu) {
                this.closeContainer();
            }

            this.nextContainerCounter();
            AbstractContainerMenu abstractcontainermenu = pMenu.createMenu(this.containerCounter, this.getInventory(), this);
            if (abstractcontainermenu == null) {
                if (this.isSpectator()) {
                    this.displayClientMessage(Component.translatable("container.spectatorCantOpen").withStyle(ChatFormatting.RED), true);
                }

                return OptionalInt.empty();
            } else {
                this.connection.send(new ClientboundOpenScreenPacket(abstractcontainermenu.containerId, abstractcontainermenu.getType(), pMenu.getDisplayName()));
                this.initMenu(abstractcontainermenu);
                this.containerMenu = abstractcontainermenu;
                return OptionalInt.of(this.containerCounter);
            }
        }
    }

    public void sendMerchantOffers(int pContainerId, MerchantOffers pOffers, int pLevel, int pXp, boolean pShowProgress, boolean pCanRestock) {
        this.connection.send(new ClientboundMerchantOffersPacket(pContainerId, pOffers, pLevel, pXp, pShowProgress, pCanRestock));
    }

    public void openHorseInventory(AbstractHorse pHorse, Container pInventory) {
        if (this.containerMenu != this.inventoryMenu) {
            this.closeContainer();
        }

        this.nextContainerCounter();
        this.connection.send(new ClientboundHorseScreenOpenPacket(this.containerCounter, pInventory.getContainerSize(), pHorse.getId()));
        this.containerMenu = new HorseInventoryMenu(this.containerCounter, this.getInventory(), pInventory, pHorse);
        this.initMenu(this.containerMenu);
    }

    public void openItemGui(ItemStack pStack, InteractionHand pHand) {
        if (pStack.is(Items.WRITTEN_BOOK)) {
            if (WrittenBookItem.resolveBookComponents(pStack, this.createCommandSourceStack(), this)) {
                this.containerMenu.broadcastChanges();
            }

            this.connection.send(new ClientboundOpenBookPacket(pHand));
        }
    }

    public void openCommandBlock(CommandBlockEntity pCommandBlock) {
        this.connection.send(ClientboundBlockEntityDataPacket.create(pCommandBlock, BlockEntity::saveWithoutMetadata));
    }

    public void closeContainer() {
        this.connection.send(new ClientboundContainerClosePacket(this.containerMenu.containerId));
        this.doCloseContainer();
    }

    public void doCloseContainer() {
        this.containerMenu.removed(this);
        this.inventoryMenu.transferState(this.containerMenu);
        this.containerMenu = this.inventoryMenu;
    }

    public void setPlayerInput(float pStrafe, float pForward, boolean pJumping, boolean pSneaking) {
        if (this.isPassenger()) {
            if (pStrafe >= -1.0F && pStrafe <= 1.0F) {
                this.xxa = pStrafe;
            }

            if (pForward >= -1.0F && pForward <= 1.0F) {
                this.zza = pForward;
            }

            this.jumping = pJumping;
            this.setShiftKeyDown(pSneaking);
        }
    }

    public void awardStat(Stat<?> pStat, int pAmount) {
        this.stats.increment(this, pStat, pAmount);
        this.getScoreboard()
                .forAllObjectives(
                        pStat,
                        this.getScoreboardName(),
                        p_8996_ -> {
                            p_8996_.add(pAmount);
                        });
    }

    public void resetStat(Stat<?> pStat) {
        this.stats.setValue(this, pStat, 0);
        this.getScoreboard().forAllObjectives(pStat, this.getScoreboardName(), Score::reset);
    }

    public int awardRecipes(Collection<Recipe<?>> pRecipes) {
        return this.recipeBook.addRecipes(pRecipes, this);
    }

    public void awardRecipesByKey(ResourceLocation[] pRecipesKeys) {
        List<Recipe<?>> list = Lists.newArrayList();

        for (ResourceLocation resourcelocation : pRecipesKeys) {
            this.server.getRecipeManager().byKey(resourcelocation).ifPresent(list::add);
        }

        this.awardRecipes(list);
    }

    public int resetRecipes(Collection<Recipe<?>> pRecipes) {
        return this.recipeBook.removeRecipes(pRecipes, this);
    }

    public void giveExperiencePoints(int pXpPoints) {
        super.giveExperiencePoints(pXpPoints);
        this.lastSentExp = -1;
    }

    public void disconnect() {
        this.disconnected = true;
        this.ejectPassengers();
        if (this.isSleeping()) {
            this.stopSleepInBed(true, false);
        }
    }

    public boolean hasDisconnected() {
        return this.disconnected;
    }

    public void resetSentInfo() {
        this.lastSentHealth = -1.0E8F;
    }

    public void displayClientMessage(Component pChatComponent, boolean pActionBar) {
        this.sendSystemMessage(pChatComponent, pActionBar);
    }

    protected void completeUsingItem() {
        if (!this.useItem.isEmpty() && this.isUsingItem()) {
            this.connection.send(new ClientboundEntityEventPacket(this, (byte) 9));
            super.completeUsingItem();
        }
    }

    public void lookAt(EntityAnchorArgument.Anchor pAnchor, Vec3 pTarget) {
        this.lookAt(pAnchor, SectorVec3.fromApproximate(pTarget));
    }

    public void lookAt(EntityAnchorArgument.Anchor pAnchor, SectorVec3 pTarget) {
        super.lookAt(pAnchor, pTarget);
        this.connection.send(new ClientboundPlayerLookAtPacket(pAnchor, pTarget));
    }

    public void lookAt(EntityAnchorArgument.Anchor pFromAnchor, Entity pEntity, EntityAnchorArgument.Anchor pToAnchor) {
        SectorVec3 vec3 = pToAnchor.applyExact(pEntity);
        super.lookAt(pFromAnchor, vec3);
        this.connection.send(new ClientboundPlayerLookAtPacket(pFromAnchor, pEntity, pToAnchor));
    }

    public void restoreFrom(ServerPlayer pThat, boolean pKeepEverything) {
        this.textFilteringEnabled = pThat.textFilteringEnabled;
        this.gameMode.setGameModeForPlayer(pThat.gameMode.getGameModeForPlayer(), pThat.gameMode.getPreviousGameModeForPlayer());
        if (pKeepEverything) {
            this.getInventory().replaceWith(pThat.getInventory());
            this.setHealth(pThat.getHealth());
            this.foodData = pThat.foodData;
            this.experienceLevel = pThat.experienceLevel;
            this.totalExperience = pThat.totalExperience;
            this.experienceProgress = pThat.experienceProgress;
            this.setScore(pThat.getScore());
            this.portalEntrancePos = pThat.portalEntrancePos;
        } else if (this.level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY) || pThat.isSpectator()) {
            this.getInventory().replaceWith(pThat.getInventory());
            this.experienceLevel = pThat.experienceLevel;
            this.totalExperience = pThat.totalExperience;
            this.experienceProgress = pThat.experienceProgress;
            this.setScore(pThat.getScore());
        }

        this.enchantmentSeed = pThat.enchantmentSeed;
        this.enderChestInventory = pThat.enderChestInventory;
        this.getEntityData().set(DATA_PLAYER_MODE_CUSTOMISATION, pThat.getEntityData().get(DATA_PLAYER_MODE_CUSTOMISATION));
        this.lastSentExp = -1;
        this.lastSentHealth = -1.0F;
        this.lastSentFood = -1;
        this.recipeBook.copyOverData(pThat.recipeBook);
        this.seenCredits = pThat.seenCredits;
        this.enteredNetherPosition = pThat.enteredNetherPosition;
        this.setShoulderEntityLeft(pThat.getShoulderEntityLeft());
        this.setShoulderEntityRight(pThat.getShoulderEntityRight());
        this.setLastDeathLocation(pThat.getLastDeathLocation());
    }

    protected void onEffectAdded(MobEffectInstance pInstance, @Nullable Entity pEntity) {
        super.onEffectAdded(pInstance, pEntity);
        this.connection.send(new ClientboundUpdateMobEffectPacket(this.getId(), pInstance));
        if (pInstance.getEffect() == MobEffects.LEVITATION) {
            this.levitationStartTime = this.tickCount;
            this.levitationStartPos = this.exactPositionVector();
        }

        CriteriaTriggers.EFFECTS_CHANGED.trigger(this, pEntity);
    }

    protected void onEffectUpdated(MobEffectInstance pEffectInstance, boolean pForced, @Nullable Entity pEntity) {
        super.onEffectUpdated(pEffectInstance, pForced, pEntity);
        this.connection.send(new ClientboundUpdateMobEffectPacket(this.getId(), pEffectInstance));
        CriteriaTriggers.EFFECTS_CHANGED.trigger(this, pEntity);
    }

    protected void onEffectRemoved(MobEffectInstance pEffect) {
        super.onEffectRemoved(pEffect);
        this.connection.send(new ClientboundRemoveMobEffectPacket(this.getId(), pEffect.getEffect()));
        if (pEffect.getEffect() == MobEffects.LEVITATION) {
            this.levitationStartPos = null;
        }

        CriteriaTriggers.EFFECTS_CHANGED.trigger(this, (Entity) null);
    }

    public void teleportTo(double pX, double pY, double pZ) {
        this.connection.teleport(pX, pY, pZ, this.getYRot(), this.getXRot());
    }

    public void teleportTo(SectorVec3 position) {
        this.connection.teleportExact(position, this.getYRot(), this.getXRot());
    }

    public void moveTo(double pX, double pY, double pZ) {
        this.teleportTo(pX, pY, pZ);
        this.connection.resetPosition();
    }

    public void moveTo(SectorVec3 position) {
        this.connection.teleportExact(position, this.getYRot(), this.getXRot());
        this.connection.resetPosition();
    }

    public void crit(Entity pEntityHit) {
        this.getLevel().getChunkSource().broadcastAndSend(this, new ClientboundAnimatePacket(pEntityHit, 4));
    }

    public void magicCrit(Entity pEntityHit) {
        this.getLevel().getChunkSource().broadcastAndSend(this, new ClientboundAnimatePacket(pEntityHit, 5));
    }

    public void onUpdateAbilities() {
        if (this.connection != null) {
            this.connection.send(new ClientboundPlayerAbilitiesPacket(this.getAbilities()));
            this.updateInvisibilityStatus();
        }
    }

    public ServerLevel getLevel() {
        return (ServerLevel) this.level;
    }

    public boolean setGameMode(GameType pGameMode) {
        if (!this.gameMode.changeGameModeForPlayer(pGameMode)) {
            return false;
        } else {
            this.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.CHANGE_GAME_MODE, (float) pGameMode.getId()));
            if (pGameMode == GameType.SPECTATOR) {
                this.removeEntitiesOnShoulder();
                this.stopRiding();
            } else {
                this.setCamera(this);
            }

            this.onUpdateAbilities();
            this.updateEffectVisibility();
            return true;
        }
    }

    public boolean isSpectator() {
        return this.gameMode.getGameModeForPlayer() == GameType.SPECTATOR;
    }

    public boolean isCreative() {
        return this.gameMode.getGameModeForPlayer() == GameType.CREATIVE;
    }

    public void sendSystemMessage(Component pComponent) {
        this.sendSystemMessage(pComponent, false);
    }

    public void sendSystemMessage(Component pComponent, boolean pBypassHiddenChat) {
        if (this.acceptsSystemMessages(pBypassHiddenChat)) {
            this.connection.send(
                    new ClientboundSystemChatPacket(pComponent, pBypassHiddenChat),
                    PacketSendListener.exceptionallySend(() -> {
                        if (this.acceptsSystemMessages(false)) {
                            int i = 256;
                            String s = pComponent.getString(256);
                            Component component = Component.literal(s).withStyle(ChatFormatting.YELLOW);
                            return new ClientboundSystemChatPacket(Component.translatable("multiplayer.message_not_delivered", component).withStyle(ChatFormatting.RED), false);
                        } else {
                            return null;
                        }
                    }));
        }
    }

    public void sendChatMessage(OutgoingPlayerChatMessage pMessage, boolean pShouldFilter, ChatType.Bound pBoundChatType) {
        if (this.acceptsChatMessages()) {
            pMessage.sendToPlayer(this, pShouldFilter, pBoundChatType);
        }
    }

    public void sendChatHeader(SignedMessageHeader pHeader, MessageSignature pHeaderSignature, byte[] pBodyDigest) {
        if (this.acceptsChatMessages()) {
            this.connection.send(new ClientboundPlayerChatHeaderPacket(pHeader, pHeaderSignature, pBodyDigest));
        }
    }

    public String getIpAddress() {
        String s = this.connection.connection.getRemoteAddress().toString();
        s = s.substring(s.indexOf("/") + 1);
        return s.substring(0, s.indexOf(":"));
    }

    public void updateOptions(ServerboundClientInformationPacket pPacket) {
        this.chatVisibility = pPacket.chatVisibility();
        this.canChatColor = pPacket.chatColors();
        this.textFilteringEnabled = pPacket.textFilteringEnabled();
        this.allowsListing = pPacket.allowsListing();
        this.getEntityData().set(DATA_PLAYER_MODE_CUSTOMISATION, (byte) pPacket.modelCustomisation());
        this.getEntityData().set(DATA_PLAYER_MAIN_HAND, (byte) (pPacket.mainHand() == HumanoidArm.LEFT ? 0 : 1));
    }

    public boolean canChatInColor() {
        return this.canChatColor;
    }

    public ChatVisiblity getChatVisibility() {
        return this.chatVisibility;
    }

    private boolean acceptsSystemMessages(boolean pBypassHiddenChat) {
        return this.chatVisibility == ChatVisiblity.HIDDEN ? pBypassHiddenChat : true;
    }

    private boolean acceptsChatMessages() {
        return this.chatVisibility == ChatVisiblity.FULL;
    }

    public void sendTexturePack(String pUrl, String pHash, boolean pRequired, @Nullable Component pPrompt) {
        this.connection.send(new ClientboundResourcePackPacket(pUrl, pHash, pRequired, pPrompt));
    }

    public void sendServerStatus(ServerStatus p_215110_) {
        this.connection.send(new ClientboundServerDataPacket(p_215110_.getDescription(), p_215110_.getFavicon(), p_215110_.previewsChat()));
    }

    protected int getPermissionLevel() {
        return this.server.getProfilePermissions(this.getGameProfile());
    }

    public void resetLastActionTime() {
        this.lastActionTime = Util.getMillis();
    }

    public ServerStatsCounter getStats() {
        return this.stats;
    }

    public ServerRecipeBook getRecipeBook() {
        return this.recipeBook;
    }

    protected void updateInvisibilityStatus() {
        if (this.isSpectator()) {
            this.removeEffectParticles();
            this.setInvisible(true);
        } else {
            super.updateInvisibilityStatus();
        }
    }

    public Entity getCamera() {
        return (Entity) (this.camera == null ? this : this.camera);
    }

    public void setCamera(@Nullable Entity pEntityToSpectate) {
        Entity entity = this.getCamera();
        this.camera = (Entity) (pEntityToSpectate == null ? this : pEntityToSpectate);
        if (entity != this.camera) {
            this.connection.send(new ClientboundSetCameraPacket(this.camera));
            this.teleportTo(this.camera.sectorPosition());
        }
    }

    protected void processPortalCooldown() {
        if (!this.isChangingDimension) {
            super.processPortalCooldown();
        }
    }

    public void attack(Entity pTargetEntity) {
        if (this.gameMode.getGameModeForPlayer() == GameType.SPECTATOR) {
            this.setCamera(pTargetEntity);
        } else {
            super.attack(pTargetEntity);
        }
    }

    public long getLastActionTime() {
        return this.lastActionTime;
    }

    @Nullable
    public Component getTabListDisplayName() {
        return null;
    }

    public void swing(InteractionHand pHand) {
        super.swing(pHand);
        this.resetAttackStrengthTicker();
    }

    public boolean isChangingDimension() {
        return this.isChangingDimension;
    }

    public void hasChangedDimension() {
        this.isChangingDimension = false;
    }

    public PlayerAdvancements getAdvancements() {
        return this.advancements;
    }

    public void teleportTo(ServerLevel pNewLevel, double pX, double pY, double pZ, float pYaw, float pPitch) {
        if (this.hasSectorPosition()) {
            this.teleportTo(pNewLevel, SectorVec3.fromApproximate(pX, pY, pZ), pYaw, pPitch);
            return;
        }

        this.teleportToVanilla(pNewLevel, pX, pY, pZ, pYaw, pPitch);
    }

    /** Dimension-aware teleport that keeps the split X/Z coordinate all the way through the player and network state transitions. */
    public void teleportTo(ServerLevel level, SectorVec3 position, float yRot, float xRot) {
        this.setCamera(this);
        this.stopRiding();
        if (level == this.level) {
            this.connection.teleportExact(position, yRot, xRot);
            return;
        }

        ServerLevel oldLevel = this.getLevel();
        LevelData leveldata = level.getLevelData();
        this.connection.send(
                new ClientboundRespawnPacket(
                        level.dimensionTypeId(),
                        level.dimension(),
                        BiomeManager.obfuscateSeed(level.getSeed()),
                        this.gameMode.getGameModeForPlayer(),
                        this.gameMode.getPreviousGameModeForPlayer(),
                        level.isDebug(),
                        level.isFlat(),
                        true,
                        this.getLastDeathLocation()));
        this.connection.send(new ClientboundChangeDifficultyPacket(leveldata.getDifficulty(), leveldata.isDifficultyLocked()));
        this.server.getPlayerList().sendPlayerPermissionLevel(this);
        oldLevel.removePlayerImmediately(this, Entity.RemovalReason.CHANGED_DIMENSION);
        this.unsetRemoved();
        this.setLevel(level);
        // Update the entity state without invoking ServerPlayer.moveTo(SectorVec3),
        // which is a network-facing method and would send a packet for the old
        // dimension before the dimension transition is complete.
        this.absMoveTo(position, yRot, xRot);
        level.addDuringCommandTeleport(this);
        this.triggerDimensionChangeTriggers(oldLevel);
        // The dimension is now authoritative for subsequent chunk tracking and
        // the final position packet.
        this.connection.teleportExact(position, yRot, xRot);
        this.server.getPlayerList().sendLevelInfo(this, level);
        this.server.getPlayerList().sendAllPlayerInfo(this);
    }

    private void teleportToVanilla(ServerLevel level, double x, double y, double z, float yRot, float xRot) {
        this.setCamera(this);
        this.stopRiding();
        if (level == this.level) {
            this.connection.teleport(x, y, z, yRot, xRot);
        } else {
            ServerLevel oldLevel = this.getLevel();
            LevelData leveldata = level.getLevelData();
            this.connection.send(
                    new ClientboundRespawnPacket(
                            level.dimensionTypeId(),
                            level.dimension(),
                            BiomeManager.obfuscateSeed(level.getSeed()),
                            this.gameMode.getGameModeForPlayer(),
                            this.gameMode.getPreviousGameModeForPlayer(),
                            level.isDebug(),
                            level.isFlat(),
                            true,
                            this.getLastDeathLocation()));
            this.connection.send(new ClientboundChangeDifficultyPacket(leveldata.getDifficulty(), leveldata.isDifficultyLocked()));
            this.server.getPlayerList().sendPlayerPermissionLevel(this);
            oldLevel.removePlayerImmediately(this, Entity.RemovalReason.CHANGED_DIMENSION);
            this.unsetRemoved();
            this.moveTo(SectorVec3.fromApproximate(x, y, z), yRot, xRot);
            this.setLevel(level);
            level.addDuringCommandTeleport(this);
            this.triggerDimensionChangeTriggers(oldLevel);
            this.connection.teleport(x, y, z, yRot, xRot);
            this.server.getPlayerList().sendLevelInfo(this, level);
            this.server.getPlayerList().sendAllPlayerInfo(this);
        }
    }

    @Nullable
    public BlockPos getRespawnPosition() {
        return this.respawnPosition;
    }

    public float getRespawnAngle() {
        return this.respawnAngle;
    }

    public ResourceKey<Level> getRespawnDimension() {
        return this.respawnDimension;
    }

    public boolean isRespawnForced() {
        return this.respawnForced;
    }

    public void setRespawnPosition(ResourceKey<Level> pDimension, @Nullable BlockPos pPosition, float pAngle, boolean pForced, boolean pSendMessage) {
        if (pPosition != null) {
            boolean flag = pPosition.equals(this.respawnPosition) && pDimension.equals(this.respawnDimension);
            if (pSendMessage && !flag) {
                this.sendSystemMessage(Component.translatable("block.minecraft.set_spawn"));
            }

            this.respawnPosition = pPosition;
            this.respawnDimension = pDimension;
            this.respawnAngle = pAngle;
            this.respawnForced = pForced;
        } else {
            this.respawnPosition = null;
            this.respawnDimension = Level.OVERWORLD;
            this.respawnAngle = 0.0F;
            this.respawnForced = false;
        }
    }

    public void trackChunk(ChunkPos pChunkPos, Packet<?> pPacket) {
        this.connection.send(pPacket);
    }

    public void untrackChunk(ChunkPos pChunkPos) {
        if (this.isAlive()) {
            this.connection.send(new ClientboundForgetLevelChunkPacket(pChunkPos.x(), pChunkPos.z()));
        }
    }

    public SectionPos getLastSectionPos() {
        return this.lastSectionPos;
    }

    public void setLastSectionPos(SectionPos pSectionPos) {
        this.lastSectionPos = pSectionPos;
    }

    public void playNotifySound(SoundEvent pSound, SoundSource pSource, float pVolume, float pPitch) {
        this.connection.send(new ClientboundSoundPacket(pSound, pSource, this.sectorPosition(), pVolume, pPitch, this.random.nextLong()));
    }

    public Packet<?> getAddEntityPacket() {
        return new ClientboundAddPlayerPacket(this);
    }

    public ItemEntity drop(ItemStack pDroppedItem, boolean pDropAround, boolean pTraceItem) {
        ItemEntity itementity = super.drop(pDroppedItem, pDropAround, pTraceItem);
        if (itementity == null) {
            return null;
        } else {
            this.level.addFreshEntity(itementity);
            ItemStack itemstack = itementity.getItem();
            if (pTraceItem) {
                if (!itemstack.isEmpty()) {
                    this.awardStat(Stats.ITEM_DROPPED.get(itemstack.getItem()), pDroppedItem.getCount());
                }

                this.awardStat(Stats.DROP);
            }

            return itementity;
        }
    }

    public TextFilter getTextFilter() {
        return this.textFilter;
    }

    public void setLevel(ServerLevel pLevel) {
        this.level = pLevel;
        this.gameMode.setLevel(pLevel);
    }

    @Nullable
    private static GameType readPlayerMode(@Nullable CompoundTag p_143414_, String p_143415_) {
        return p_143414_ != null && p_143414_.contains(p_143415_, 99) ? GameType.byId(p_143414_.getInt(p_143415_)) : null;
    }

    private GameType calculateGameModeForNewPlayer(@Nullable GameType p_143424_) {
        GameType gametype = this.server.getForcedGameType();
        if (gametype != null) {
            return gametype;
        } else {
            return p_143424_ != null ? p_143424_ : this.server.getDefaultGameType();
        }
    }

    public void loadGameTypes(@Nullable CompoundTag pTag) {
        this.gameMode.setGameModeForPlayer(this.calculateGameModeForNewPlayer(readPlayerMode(pTag, "playerGameType")), readPlayerMode(pTag, "previousPlayerGameType"));
    }

    private void storeGameTypes(CompoundTag pTag) {
        pTag.putInt("playerGameType", this.gameMode.getGameModeForPlayer().getId());
        GameType gametype = this.gameMode.getPreviousGameModeForPlayer();
        if (gametype != null) {
            pTag.putInt("previousPlayerGameType", gametype.getId());
        }
    }

    public boolean isTextFilteringEnabled() {
        return this.textFilteringEnabled;
    }

    public boolean shouldFilterMessageTo(ServerPlayer pPlayer) {
        if (pPlayer == this) {
            return false;
        } else {
            return this.textFilteringEnabled || pPlayer.textFilteringEnabled;
        }
    }

    public boolean mayInteract(Level pLevel, BlockPos pPos) {
        return super.mayInteract(pLevel, pPos) && pLevel.mayInteract(this, pPos);
    }

    protected void updateUsingItem(ItemStack pUsingItem) {
        CriteriaTriggers.USING_ITEM.trigger(this, pUsingItem);
        super.updateUsingItem(pUsingItem);
    }

    public boolean drop(boolean pDropStack) {
        Inventory inventory = this.getInventory();
        ItemStack itemstack = inventory.removeFromSelected(pDropStack);
        this.containerMenu
                .findSlot(inventory, inventory.selected)
                .ifPresent(p_182293_ -> {
                    this.containerMenu.setRemoteSlot(p_182293_, inventory.getSelected());
                });
        return this.drop(itemstack, false, true) != null;
    }

    public boolean allowsListing() {
        return this.allowsListing;
    }

    public void onItemPickup(ItemEntity pItemEntity) {
        super.onItemPickup(pItemEntity);
        Entity entity = pItemEntity.getThrower() != null ? this.getLevel().getEntity(pItemEntity.getThrower()) : null;
        if (entity != null) {
            CriteriaTriggers.THROWN_ITEM_PICKED_UP_BY_PLAYER.trigger(this, pItemEntity.getItem(), entity);
        }
    }
}
