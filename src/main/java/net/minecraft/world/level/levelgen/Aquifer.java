package net.minecraft.world.level.levelgen;

import net.minecraft.core.Int1088;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.biome.OverworldBiomeBuilder;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.synth.NoiseSampling;

import java.util.Arrays;

import javax.annotation.Nullable;

public interface Aquifer {
    static Aquifer create(NoiseChunk pChunk, ChunkPos pChunkPos, NoiseRouter pNoiseRouter, PositionalRandomFactory pPositionalRandomFactory, int pMinY, int pHeight, Aquifer.FluidPicker pGlobalFluidPicker) {
        return new Aquifer.NoiseBasedAquifer(pChunk, pChunkPos, pNoiseRouter, pPositionalRandomFactory, pMinY, pHeight, pGlobalFluidPicker);
    }

    static Aquifer create(NoiseChunk chunk, ChunkPos pos, NoiseRouter router, TerrainKernel.Columns columns, PositionalRandomFactory random, int minY, int height, Aquifer.FluidPicker picker) {
        return new NoiseBasedAquifer(chunk, pos, router, columns.erosion, columns.depth, random, minY, height, picker);
    }

    static Aquifer createDisabled(final Aquifer.FluidPicker pDefaultFluid) {
        return new Aquifer() {
            @Nullable
            public BlockState computeSubstance(DensityFunction.FunctionContext p_208172_, double p_208173_) {
                if (p_208173_ > 0.0D) return null;
                return pDefaultFluid.computeFluid(coordinate(p_208172_, true), p_208172_.blockY(), coordinate(p_208172_, false)).at(p_208172_.blockY());
            }

            public boolean shouldScheduleFluidUpdate() {
                return false;
            }
        };
    }

    @Nullable
    BlockState computeSubstance(DensityFunction.FunctionContext pContext, double pSubstance);

    boolean shouldScheduleFluidUpdate();

    public interface FluidPicker {
        Aquifer.FluidStatus computeFluid(Int1088 pX, int pY, Int1088 pZ);

        default Aquifer.FluidStatus computeFluid(long x, int y, long z) {
            return computeFluid(Int1088.fromLong(x), y, Int1088.fromLong(z));
        }
    }

    private static Int1088 coordinate(DensityFunction.FunctionContext context, boolean x) {
        return ContextCoordinates.copy(context, x);
    }

    public static final class FluidStatus {
        final int fluidLevel;
        final BlockState fluidType;
        private final boolean extrapolatedWater;

        public FluidStatus(int pFluidLevel, BlockState pFluidType) {
            this(pFluidLevel, pFluidType, false);
        }

        private FluidStatus(int pFluidLevel, BlockState pFluidType, boolean extrapolatedWater) {
            this.fluidLevel = pFluidLevel;
            this.fluidType = pFluidType;
            this.extrapolatedWater = extrapolatedWater;
        }

        public BlockState at(int pY) {
            // The configured sea level is inclusive: an ocean may occupy the
            // block at sea level itself, not only the blocks below it.
            return pY <= this.fluidLevel ? this.fluidType : Blocks.AIR.defaultBlockState();
        }
    }

    public static class NoiseBasedAquifer implements Aquifer {
        private static final int PRESSURE_DISTANCE_GAP = 25;
        private static final int FLOWING_UPDATE_DISTANCE_GAP = 12 * 12 - 10 * 10;
        private final NoiseChunk noiseChunk;
        private final DensityFunction barrierNoise;
        private final DensityFunction fluidLevelFloodednessNoise;
        private final DensityFunction fluidLevelSpreadNoise;
        private final DensityFunction lavaNoise;
        private final PositionalRandomFactory.At positionalRandom;
        private final Aquifer.FluidStatus[] aquiferCache;
        // Centers are bounded chunk-local coordinates, not world positions.
        private final int[] centerX;
        private final int[] centerY;
        private final int[] centerZ;
        // Like interpolation and fluid-update state, this scratch is chunk-thread confined.
        private double pressureNoise;
        private final SamplingContext samplingContext = new SamplingContext();
        private final NoiseSampling.ExtrapolationCapture floodednessCapture = new NoiseSampling.ExtrapolationCapture();
        // Bounded local axes cover all centers and their surface-sampling offsets.
        private final Int1088[][] sampleX = new Int1088[3][128];
        private final Int1088[][] sampleZ = new Int1088[3][128];
        // A cell's twelve candidates do not change as blocks traverse it.
        private long candidateGridX = Long.MIN_VALUE;
        private int candidateGridY = Integer.MIN_VALUE;
        private long candidateGridZ = Long.MIN_VALUE;
        private final int[] candidates = new int[12];
        private final Aquifer.FluidPicker globalFluidPicker;
        private final DensityFunction erosion;
        private final DensityFunction depth;
        private boolean shouldScheduleFluidUpdate;
        private final Int1088 originX;
        private final Int1088 originZ;
        private final Int1088 originGridX;
        private final Int1088 originGridZ;
        private final Int1088[] seedX;
        private final Int1088[] seedZ;
        private final Int1088[] columnX = new Int1088[16];
        private final Int1088[] columnZ = new Int1088[16];
        private final Int1088[] localX = new Int1088[16];
        private final Int1088[] localZ = new Int1088[16];
        private final long minGridX;
        private final int minGridY;
        private final long minGridZ;
        private final int gridSizeX;
        private final int gridSizeZ;
        private int fluidCeiling = Integer.MIN_VALUE;
        private static final int[][] SURFACE_SAMPLING_OFFSETS_IN_CHUNKS = new int[][] {{-2, -1}, {-1, -1}, {0, -1}, {1, -1}, {-3, 0}, {-2, 0}, {-1, 0}, {0, 0}, {1, 0}, {-2, 1}, {-1, 1}, {0, 1}, {1, 1}};

        NoiseBasedAquifer(NoiseChunk pNoiseChunk, ChunkPos pChunkPos, NoiseRouter pNoiseRouter, PositionalRandomFactory pPositionalRandomFactory, int pMinY, int pHeight, Aquifer.FluidPicker pGlobalFluidPicker) {
            this(pNoiseChunk, pChunkPos, pNoiseRouter, pNoiseRouter.erosion(), pNoiseRouter.depth(), pPositionalRandomFactory, pMinY, pHeight, pGlobalFluidPicker);
        }

        private NoiseBasedAquifer(NoiseChunk pNoiseChunk, ChunkPos pChunkPos, NoiseRouter pNoiseRouter, DensityFunction erosion, DensityFunction depth,
                PositionalRandomFactory pPositionalRandomFactory, int pMinY, int pHeight, Aquifer.FluidPicker pGlobalFluidPicker) {
            this.noiseChunk = pNoiseChunk;
            this.barrierNoise = pNoiseRouter.barrierNoise();
            this.fluidLevelFloodednessNoise = pNoiseRouter.fluidLevelFloodednessNoise();
            this.fluidLevelSpreadNoise = pNoiseRouter.fluidLevelSpreadNoise();
            this.lavaNoise = pNoiseRouter.lavaNoise();
            this.erosion = erosion;
            this.depth = depth;
            this.positionalRandom = pPositionalRandomFactory.reusableAt();
            this.originX = pChunkPos.getMinBlockX();
            this.originZ = pChunkPos.getMinBlockZ();
            this.originGridX = this.originX.shiftRight(4);
            this.originGridZ = this.originZ.shiftRight(4);
            for (int offset = 0; offset < 16; ++offset) {
                this.columnX[offset] = pChunkPos.getBlockX(offset);
                this.columnZ[offset] = pChunkPos.getBlockZ(offset);
                this.localX[offset] = this.columnX[offset];
                this.localZ[offset] = this.columnZ[offset];
            }
            // Geometry is chunk-local; noise, random and picker inputs stay absolute.
            long minGridBlockX = 0L;
            long maxGridBlockX = 15L;
            long minGridBlockZ = 0L;
            long maxGridBlockZ = 15L;
            this.minGridX = WorldBounds.addChunkOffset(this.gridX(minGridBlockX), -1L);
            this.globalFluidPicker = pGlobalFluidPicker;
            long i = WorldBounds.addChunkOffset(this.gridX(maxGridBlockX), 1L);
            this.gridSizeX = (int) (WorldBounds.signedDifferenceAsLong(i, this.minGridX) + 1L);
            this.minGridY = this.gridY(pMinY) - 1;
            int j = this.gridY(pMinY + pHeight) + 1;
            int k = j - this.minGridY + 1;
            this.minGridZ = WorldBounds.addChunkOffset(this.gridZ(minGridBlockZ), -1L);
            long l = WorldBounds.addChunkOffset(this.gridZ(maxGridBlockZ), 1L);
            this.gridSizeZ = (int) (WorldBounds.signedDifferenceAsLong(l, this.minGridZ) + 1L);
            this.seedX = new Int1088[this.gridSizeX];
            this.seedZ = new Int1088[this.gridSizeZ];
            for (int offset = 0; offset < this.gridSizeX; ++offset) {
                this.seedX[offset] = WorldBounds.addChunkOffset(this.originGridX, this.minGridX + offset);
            }
            for (int offset = 0; offset < this.gridSizeZ; ++offset) {
                this.seedZ[offset] = WorldBounds.addChunkOffset(this.originGridZ, this.minGridZ + offset);
            }
            int i1 = this.gridSizeX * k * this.gridSizeZ;
            this.aquiferCache = new Aquifer.FluidStatus[i1];
            this.centerX = new int[i1];
            this.centerY = new int[i1];
            this.centerZ = new int[i1];
            Arrays.fill(this.centerY, Integer.MIN_VALUE);
        }

        private int getIndex(long pGridX, int pGridY, long pGridZ) {
            long i = pGridX - this.minGridX;
            int j = pGridY - this.minGridY;
            long k = pGridZ - this.minGridZ;
            return (int) ((j * this.gridSizeZ + k) * this.gridSizeX + i);
        }

        /** Conservative chunk-wide ceiling for the built-in global fluid picker, including pressure. */
        int fluidCeiling(int seaLevel) {
            if (this.fluidCeiling != Integer.MIN_VALUE) return this.fluidCeiling;
            // Surface early returns can pick either global status (including
            // lava in Amplified's lowest columns). Five blocks above both
            // levels, differing statuses have pressure < -2 and never sample
            // even an extrapolating barrier noise.
            int ceiling = (int) Math.min(Integer.MAX_VALUE, (long) Math.max(seaLevel, -54) + 4);
            // For blocks 0..15, candidate centers occupy grids -1..1 with
            // offsets 0..9. preliminarySurfaceLevel rounds those to 0, 4, 8.
            for (int gx = -1; gx <= 1; ++gx) for (int gz = -1; gz <= 1; ++gz) {
                for (int dx = 0; dx <= 8; dx += 4) for (int dz = 0; dz <= 8; dz += 4) {
                    int surface = this.noiseChunk.preliminarySurfaceLevel(
                            this.sampleCoordinate(gx * 16 + dx, true, 0), this.sampleCoordinate(gz * 16 + dz, false, 0));
                    // No-surface is a sentinel, not a height; adding the
                    // margin in int arithmetic would incorrectly wrap it.
                    if (surface == Integer.MAX_VALUE) return this.fluidCeiling = Integer.MAX_VALUE;
                    // computeFluid's central (0,0) surface probe returns the
                    // global picker above surface + 8 + 12, regardless of the
                    // other SURFACE_SAMPLING_OFFSETS_IN_CHUNKS. Earlier surface
                    // returns also use that picker. Allow two further 12-block
                    // layers for the lowest candidate center. Then every
                    // candidate uses a global status, with no local fluid
                    // surface or positive pressure able to make a solid.
                    ceiling = (int) Math.min(Integer.MAX_VALUE, Math.max((long) ceiling, (long) surface + 8 + 12 + 24));
                }
            }
            return this.fluidCeiling = ceiling;
        }

        @Nullable
        public BlockState computeSubstance(DensityFunction.FunctionContext pContext, double pSubstance) {
            if (pSubstance > 0.0D) {
                this.shouldScheduleFluidUpdate = false;
                return null;
            } else {
                Int1088 globalX = this.columnCoordinate(pContext, true);
                int j = pContext.blockY();
                Int1088 globalZ = this.columnCoordinate(pContext, false);
                Aquifer.FluidStatus aquifer$fluidstatus = this.globalFluidPicker.computeFluid(globalX, j, globalZ);
                if (aquifer$fluidstatus.at(j).is(Blocks.LAVA)) {
                    this.shouldScheduleFluidUpdate = false;
                    return Blocks.LAVA.defaultBlockState();
                } else {
                    // Do not translate geometry for the global-lava fast path.
                    long i = this.localCoordinate(globalX, true);
                    long k = this.localCoordinate(globalZ, false);
                    long l = this.gridX(i - 5L);
                    int i1 = Math.floorDiv(j + 1, 12);
                    long j1 = this.gridZ(k - 5L);
                    int k1 = Integer.MAX_VALUE;
                    int l1 = Integer.MAX_VALUE;
                    int i2 = Integer.MAX_VALUE;
                    int j2 = -1;
                    int k2 = -1;
                    int l2 = -1;

                    if (l != this.candidateGridX || i1 != this.candidateGridY || j1 != this.candidateGridZ) {
                        this.updateCandidates(l, i1, j1);
                    }
                    // Each center is in the current or an adjacent grid cell.
                    // Its distance from the sample fits in an int, even at world edges.
                    for (int candidate = 0; candidate < this.candidates.length; ++candidate) {
                        int index = this.candidates[candidate];
                        int dx = this.centerX[index] - (int) i;
                        int dy = this.centerY[index] - j;
                        int dz = this.centerZ[index] - (int) k;
                        int distance = dx * dx + dy * dy + dz * dz;
                        if (k1 >= distance) {
                            l2 = k2;
                            k2 = j2;
                            j2 = index;
                            i2 = l1;
                            l1 = k1;
                            k1 = distance;
                        } else if (l1 >= distance) {
                            l2 = k2;
                            k2 = index;
                            i2 = l1;
                            l1 = distance;
                        } else if (i2 >= distance) {
                            l2 = index;
                            i2 = distance;
                        }
                    }

                    Aquifer.FluidStatus aquifer$fluidstatus1 = this.getAquiferStatus(j2);
                    int distanceGap = l1 - k1;
                    BlockState blockstate = aquifer$fluidstatus1.at(j);
                    if (distanceGap >= PRESSURE_DISTANCE_GAP) {
                        this.shouldScheduleFluidUpdate = distanceGap <= FLOWING_UPDATE_DISTANCE_GAP;
                        return this.filterWaterOutput(aquifer$fluidstatus1, blockstate);
                    } else if (blockstate.is(Blocks.WATER) && this.globalFluidPicker.computeFluid(globalX, j - 1, globalZ).at(j - 1).is(Blocks.LAVA)) {
                        this.shouldScheduleFluidUpdate = true;
                        return this.filterWaterOutput(aquifer$fluidstatus1, blockstate);
                    } else {
                        // No pressure can make NaN density solid. Still select the same
                        // nearest fluid and preserve the ordinary update/filter decisions.
                        if (Double.isNaN(pSubstance)) {
                            this.shouldScheduleFluidUpdate = true;
                            return this.filterWaterOutput(aquifer$fluidstatus1, blockstate);
                        }
                        return this.computePressureSubstance(pContext, pSubstance, aquifer$fluidstatus1, blockstate, k2, l2, distanceGap, i2 - l1);
                    }
                }
            }
        }

        private void updateCandidates(long gridX, int gridY, long gridZ) {
            int xIndex = (int) (gridX - this.minGridX);
            int zIndex = (int) (gridZ - this.minGridZ);
            int next = 0;
            // Keep the original X/Y/Z ordering: equal distances select the later center.
            for (int dx = 0; dx <= 1; ++dx)
                for (int dy = -1; dy <= 1; ++dy) {
                    int base = this.getIndex(gridX + dx, gridY + dy, gridZ);
                    for (int dz = 0; dz <= 1; ++dz) {
                        int index = base + dz * this.gridSizeX;
                        if (this.centerY[index] == Integer.MIN_VALUE) {
                            RandomSource random = this.positionalRandom.at(this.seedX[xIndex + dx], gridY + dy, this.seedZ[zIndex + dz]);
                            this.centerX[index] = (int) ((gridX + dx) * 16 + random.nextInt(10));
                            this.centerY[index] = (gridY + dy) * 12 + random.nextInt(9);
                            this.centerZ[index] = (int) ((gridZ + dz) * 16 + random.nextInt(10));
                        }
                        this.candidates[next++] = index;
                    }
                }
            this.candidateGridX = gridX;
            this.candidateGridY = gridY;
            this.candidateGridZ = gridZ;
        }

        @Nullable
        private BlockState computePressureSubstance(
                DensityFunction.FunctionContext context,
                double substance,
                Aquifer.FluidStatus first,
                BlockState state,
                int secondIndex,
                int thirdIndex,
                int firstSecondGap,
                int secondThirdGap) {
            this.pressureNoise = Double.NaN;
            Aquifer.FluidStatus second = this.getAquiferStatus(secondIndex);
            double firstSecondSimilarity = similarity(firstSecondGap);
            if (first != second && substance + firstSecondSimilarity * this.calculatePressure(context, first, second) > 0.0D) {
                this.shouldScheduleFluidUpdate = false;
                return null;
            }
            // Distances are sorted, so the third center cannot interact with
            // either of the others if it is already too far from the second.
            if (secondThirdGap >= PRESSURE_DISTANCE_GAP) {
                this.shouldScheduleFluidUpdate = true;
                return this.filterWaterOutput(first, state);
            }
            Aquifer.FluidStatus third = this.getAquiferStatus(thirdIndex);
            int firstThirdGap = firstSecondGap + secondThirdGap;
            if (first != third && firstThirdGap < PRESSURE_DISTANCE_GAP
                    && substance + firstSecondSimilarity * similarity(firstThirdGap) * this.calculatePressure(context, first, third) > 0.0D) {
                this.shouldScheduleFluidUpdate = false;
                return null;
            }
            if (second != third
                    && substance + firstSecondSimilarity * similarity(secondThirdGap) * this.calculatePressure(context, second, third) > 0.0D) {
                this.shouldScheduleFluidUpdate = false;
                return null;
            }
            this.shouldScheduleFluidUpdate = true;
            return this.filterWaterOutput(first, state);
        }

        public boolean shouldScheduleFluidUpdate() {
            return this.shouldScheduleFluidUpdate;
        }

        private long localCoordinate(Int1088 coordinate, boolean x) {
            int offset = (int) (coordinate.lowLimb() & 15L);
            Int1088[] local = x ? this.localX : this.localZ;
            // Identity, not low bits alone, proves membership in this aligned chunk.
            if (coordinate == local[offset]) return offset;
            long difference = WorldBounds.signedDifferenceAsLong(coordinate, x ? this.originX : this.originZ);
            if (difference == offset) local[offset] = coordinate;
            return difference;
        }

        private Int1088 columnCoordinate(DensityFunction.FunctionContext context, boolean x) {
            if (context == this.noiseChunk) {
                Int1088 interpolated = x ? this.noiseChunk.interpolatedBlockX() : this.noiseChunk.interpolatedBlockZ();
                if (interpolated != null) return interpolated;
            }
            // Low bits select a candidate, never identity: verify every significant limb.
            int length = x ? context.blockXLimbCount() : context.blockZLimbCount();
            long low = x ? context.blockXLow() : context.blockZLow();
            Int1088 candidate = (x ? this.columnX : this.columnZ)[(int) (low & 15L)];
            if (candidate.limbCount() == length) {
                int index = 0;
                while (index < length && candidate.limb(index) == (x ? context.blockXLimb(index) : context.blockZLimb(index))) {
                    ++index;
                }
                if (index == length) return candidate;
            }
            return coordinate(context, x);
        }

        private BlockState filterWaterOutput(Aquifer.FluidStatus status, BlockState state) {
            if (status.extrapolatedWater && state.is(Blocks.WATER)) {
                this.shouldScheduleFluidUpdate = false;
                return Blocks.AIR.defaultBlockState();
            }
            return state;
        }

        private static double similarity(int distanceGap) {
            return 1.0D - (double) distanceGap / PRESSURE_DISTANCE_GAP;
        }

        private double calculatePressure(DensityFunction.FunctionContext context, FluidStatus first, FluidStatus second) {
            int y = context.blockY();
            if (first.fluidType != second.fluidType && y <= first.fluidLevel && y <= second.fluidLevel
                    && (first.fluidType.is(Blocks.LAVA) && second.fluidType.is(Blocks.WATER)
                    || first.fluidType.is(Blocks.WATER) && second.fluidType.is(Blocks.LAVA))) return 2.0D;

            int gap = Math.abs(first.fluidLevel - second.fluidLevel);
            if (gap == 0) return 0.0D;
            double midpoint = 0.5D * (first.fluidLevel + second.fluidLevel);
            double relativeY = y + 0.5D - midpoint;
            double distance = gap / 2.0D - Math.abs(relativeY);
            double pressure;
            if (relativeY > 0.0D) {
                pressure = (0.0D + distance) / (distance > 0.0D ? 1.5D : 2.5D);
            } else {
                double bias = 3.0D + distance;
                pressure = bias / (bias > 0.0D ? 3.0D : 10.0D);
            }
            double noise = 0.0D;
            if (pressure >= -2.0D && pressure <= 2.0D) {
                if (Double.isNaN(this.pressureNoise)) this.pressureNoise = this.barrierNoise.compute(context);
                noise = this.pressureNoise;
            }
            return 2.0D * (noise + pressure);
        }

        private long gridX(long pX) {
            return pX >> 4;
        }

        private int gridY(int pY) {
            return Math.floorDiv(pY, 12);
        }

        private long gridZ(long pZ) {
            return pZ >> 4;
        }

        private Aquifer.FluidStatus getAquiferStatus(int k1) {
            Aquifer.FluidStatus aquifer$fluidstatus = this.aquiferCache[k1];
            if (aquifer$fluidstatus != null) {
                return aquifer$fluidstatus;
            } else {
                Aquifer.FluidStatus aquifer$fluidstatus1 = this.computeFluid(this.centerX[k1], this.centerY[k1], this.centerZ[k1]);
                this.aquiferCache[k1] = aquifer$fluidstatus1;
                return aquifer$fluidstatus1;
            }
        }

        private Aquifer.FluidStatus computeFluid(long pX, int pY, long pZ) {
            return this.computeFluid(pX, pY, pZ, true);
        }

        private Aquifer.FluidStatus computeFluidUnfiltered(long pX, int pY, long pZ) {
            return this.computeFluid(pX, pY, pZ, false);
        }

        private Aquifer.FluidStatus computeFluid(long pX, int pY, long pZ, boolean filterWater) {
            Aquifer.FluidStatus aquifer$fluidstatus = this.pickFluid(pX, pY, pZ);
            int i = Integer.MAX_VALUE;
            int j = pY + 12;
            int k = pY - 12;
            boolean flag = false;

            for (int[] aint : SURFACE_SAMPLING_OFFSETS_IN_CHUNKS) {
                long l = pX + SectionPos.sectionToBlockCoord(aint[0]);
                long i1 = pZ + SectionPos.sectionToBlockCoord(aint[1]);
                int j1 = this.noiseChunk.preliminarySurfaceLevel(this.sampleCoordinate(l, true, 0), this.sampleCoordinate(i1, false, 0));
                int k1 = j1 + 8;
                boolean flag1 = aint[0] == 0 && aint[1] == 0;
                if (flag1 && k > k1) {
                    return aquifer$fluidstatus;
                }

                boolean flag2 = j > k1;
                if (flag2 || flag1) {
                    Aquifer.FluidStatus aquifer$fluidstatus1 = this.pickFluid(l, k1, i1);
                    if (!aquifer$fluidstatus1.at(k1).isAir()) {
                        if (flag1) {
                            flag = true;
                        }

                        if (flag2) {
                            return aquifer$fluidstatus1;
                        }
                    }
                }

                i = Math.min(i, j1);
            }

            long surface = this.computeSurfaceLevel(pX, pY, pZ, aquifer$fluidstatus, i, flag);
            int l1 = (int) surface;
            BlockState type = this.computeFluidType(pX, pY, pZ, aquifer$fluidstatus, l1);
            // Only tag locally computed water whose actual floodedness sample extrapolated.
            // Surface/ocean early returns can share picker statuses and must remain untouched.
            // Keep fluid levels/types unchanged for pressure and lava calculations.
            boolean extrapolated = filterWater && (surface & (1L << 32)) != 0 && type.is(Blocks.WATER) && l1 != DimensionType.WAY_BELOW_MIN_Y;
            if (!extrapolated && l1 == aquifer$fluidstatus.fluidLevel && type == aquifer$fluidstatus.fluidType) {
                return aquifer$fluidstatus;
            }
            return new Aquifer.FluidStatus(l1, type, extrapolated);
        }

        /** Cache exact saturated translations; shifted noise divides only after translation. */
        private Int1088 sampleCoordinate(long local, boolean x, int shift) {
            int slot = shift == 0 ? 0 : shift == 4 ? 1 : 2;
            Int1088 origin = x ? this.originX : this.originZ;
            if (local < -64 || local >= 64) {
                Int1088 absolute = WorldBounds.addBlockOffset(origin, local);
                return shift == 0 ? absolute : absolute.shiftRight(shift);
            }
            Int1088[] cache = (x ? this.sampleX : this.sampleZ)[slot];
            int index = (int) local + 64;
            Int1088 result = cache[index];
            if (result == null) {
                result = shift == 0 ? WorldBounds.addBlockOffset(origin, local) : this.sampleCoordinate(local, x, 0).shiftRight(shift);
                cache[index] = result;
            }
            return result;
        }

        private Aquifer.FluidStatus pickFluid(long x, int y, long z) {
            return this.globalFluidPicker.computeFluid(this.sampleCoordinate(x, true, 0), y, this.sampleCoordinate(z, false, 0));
        }

        private SamplingContext samplingContext(long x, int y, long z, int shift) {
            this.samplingContext.x = this.sampleCoordinate(x, true, shift);
            this.samplingContext.y = y;
            this.samplingContext.z = this.sampleCoordinate(z, false, shift);
            return this.samplingContext;
        }

        /** Translates to the global coordinate first, then divides by {@code 1 << pShift}. */
        private DensityFunction.SinglePointContext singlePointContext(long pX, int pY, long pZ, int pShift) {
            return new DensityFunction.SinglePointContext(WorldBounds.addBlockOffset(this.originX, pX).shiftRight(pShift), pY, WorldBounds.addBlockOffset(this.originZ, pZ).shiftRight(pShift));
        }

        private static final class SamplingContext implements DensityFunction.FunctionContext {
            private Int1088 x, z;
            private int y;

            public int blockXLimbCount() {
                return this.x.limbCount();
            }

            public long blockXLimb(int index) {
                return this.x.limb(index);
            }

            public int blockY() {
                return this.y;
            }

            public int blockZLimbCount() {
                return this.z.limbCount();
            }

            public long blockZLimb(int index) {
                return this.z.limb(index);
            }
        }

        // Low 32 bits are the level; bit 32 carries provenance without a result allocation.
        private long computeSurfaceLevel(long p_223910_, int p_223911_, long p_223912_, Aquifer.FluidStatus p_223913_, int p_223914_, boolean p_223915_) {
            SamplingContext densityfunction$singlepointcontext = this.samplingContext(p_223910_, p_223911_, p_223912_, 0);
            double d0;
            double d1;
            boolean extrapolated = false;
            if (OverworldBiomeBuilder.isDeepDarkRegion(this.erosion.compute(densityfunction$singlepointcontext), this.depth.compute(densityfunction$singlepointcontext))) {
                d0 = -1.0D;
                d1 = -1.0D;
            } else {
                int i = p_223914_ + 8 - p_223911_;
                int j = 64;
                double d2 = p_223915_ ? Mth.clampedMap((double) i, 0.0D, 64.0D, 1.0D, 0.0D) : 0.0D;
                double floodedness = this.floodednessCapture.sample(this.fluidLevelFloodednessNoise, densityfunction$singlepointcontext);
                extrapolated = this.floodednessCapture.extrapolated();
                double d3 = Mth.clamp(floodedness, -1.0D, 1.0D);
                double d4 = Mth.map(d2, 1.0D, 0.0D, -0.3D, 0.8D);
                double d5 = Mth.map(d2, 1.0D, 0.0D, -0.8D, 0.4D);
                d0 = d3 - d5;
                d1 = d3 - d4;
            }

            int k;
            if (d1 > 0.0D) {
                k = p_223913_.fluidLevel;
            } else if (d0 > 0.0D) {
                k = this.computeRandomizedFluidSurfaceLevel(p_223910_, p_223911_, p_223912_, p_223914_);
            } else {
                k = DimensionType.WAY_BELOW_MIN_Y;
            }

            return (k & 0xffffffffL) | (extrapolated ? 1L << 32 : 0L);
        }

        private int computeRandomizedFluidSurfaceLevel(long p_223910_, int p_223900_, long p_223901_, int p_223902_) {
            int i = 16;
            int j = 40;
            int l = Math.floorDiv(p_223900_, 40);
            int j1 = l * 40 + 20;
            int k1 = 10;
            double d0 = this.fluidLevelSpreadNoise.compute(this.samplingContext(p_223910_, l, p_223901_, 4)) * 10.0D;
            int l1 = Mth.quantize(d0, 3);
            int i2 = j1 + l1;
            return Math.min(p_223902_, i2);
        }

        private BlockState computeFluidType(long p_223904_, int p_223905_, long p_223906_, Aquifer.FluidStatus p_223907_, int p_223908_) {
            BlockState blockstate = p_223907_.fluidType;
            if (p_223908_ <= -10 && p_223908_ != DimensionType.WAY_BELOW_MIN_Y && p_223907_.fluidType != Blocks.LAVA.defaultBlockState()) {
                int l = Math.floorDiv(p_223905_, 40);
                double d0 = this.lavaNoise.compute(this.samplingContext(p_223904_, l, p_223906_, 6));
                if (Math.abs(d0) > 0.3D) {
                    blockstate = Blocks.LAVA.defaultBlockState();
                }
            }

            return blockstate;
        }
    }
}
