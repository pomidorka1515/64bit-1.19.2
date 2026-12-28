package net.minecraft.client.resources.model;

import com.google.common.collect.Lists;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.WeightedEntry;
import net.minecraft.util.random.WeightedRandom;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

@OnlyIn(Dist.CLIENT)
public class WeightedBakedModel implements BakedModel {
    private final int totalWeight;
    private final List<WeightedEntry.Wrapper<BakedModel>> list;
    private final BakedModel wrapped;

    public WeightedBakedModel(List<WeightedEntry.Wrapper<BakedModel>> pList) {
        this.list = pList;
        this.totalWeight = WeightedRandom.getTotalWeight(pList);
        this.wrapped = pList.get(0).getData();
    }

    public List<BakedQuad> getQuads(@Nullable BlockState pState, @Nullable Direction pDirection, RandomSource pRandom) {
        int index = Math.abs((int) pRandom.nextLong()) % this.totalWeight;
        // This method is called for every face during chunk rebuilds. Avoid the
        // Optional and enhanced-for iterator on the render hot path.
        for (int i = 0; i < this.list.size(); ++i) {
            WeightedEntry.Wrapper<BakedModel> entry = this.list.get(i);
            index -= entry.getWeight().asInt();
            if (index < 0) return entry.getData().getQuads(pState, pDirection, pRandom);
        }
        return Collections.emptyList();
    }

    public boolean useAmbientOcclusion() {
        return this.wrapped.useAmbientOcclusion();
    }

    public boolean isGui3d() {
        return this.wrapped.isGui3d();
    }

    public boolean usesBlockLight() {
        return this.wrapped.usesBlockLight();
    }

    public boolean isCustomRenderer() {
        return this.wrapped.isCustomRenderer();
    }

    public TextureAtlasSprite getParticleIcon() {
        return this.wrapped.getParticleIcon();
    }

    public ItemTransforms getTransforms() {
        return this.wrapped.getTransforms();
    }

    public ItemOverrides getOverrides() {
        return this.wrapped.getOverrides();
    }

    @OnlyIn(Dist.CLIENT)
    public static class Builder {
        private final List<WeightedEntry.Wrapper<BakedModel>> list = Lists.newArrayList();

        public WeightedBakedModel.Builder add(@Nullable BakedModel pModel, int pWeight) {
            if (pModel != null) {
                this.list.add(WeightedEntry.wrap(pModel, pWeight));
            }

            return this;
        }

        @Nullable
        public BakedModel build() {
            if (this.list.isEmpty()) {
                return null;
            } else {
                return (BakedModel) (this.list.size() == 1 ? this.list.get(0).getData() : new WeightedBakedModel(this.list));
            }
        }
    }
}
