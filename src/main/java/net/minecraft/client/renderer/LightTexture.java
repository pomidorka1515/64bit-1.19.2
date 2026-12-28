package net.minecraft.client.renderer;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class LightTexture implements AutoCloseable {
    public static final int FULL_BRIGHT = 15728880;
    public static final int FULL_SKY = 15728640;
    public static final int FULL_BLOCK = 240;
    private final DynamicTexture lightTexture;
    private final NativeImage lightPixels;
    private final ResourceLocation lightTextureLocation;
    private boolean updateLightTexture;
    private float blockLightRedFlicker;
    private final GameRenderer renderer;
    private final Minecraft minecraft;

    public LightTexture(GameRenderer pRenderer, Minecraft pMinecraft) {
        this.renderer = pRenderer;
        this.minecraft = pMinecraft;
        this.lightTexture = new DynamicTexture(16, 16, false);
        this.lightTextureLocation = this.minecraft.getTextureManager().register("light_map", this.lightTexture);
        this.lightPixels = this.lightTexture.getPixels();

        for (int i = 0; i < 16; ++i) {
            for (int j = 0; j < 16; ++j) {
                this.lightPixels.setPixelRGBA(j, i, -1);
            }
        }

        this.lightTexture.upload();
    }

    public void close() {
        this.lightTexture.close();
    }

    public void tick() {
        this.blockLightRedFlicker += (float) ((Math.random() - Math.random()) * Math.random() * Math.random() * 0.1D);
        this.blockLightRedFlicker *= 0.9F;
        this.updateLightTexture = true;
    }

    public void turnOffLightLayer() {
        RenderSystem.setShaderTexture(2, 0);
    }

    public void turnOnLightLayer() {
        RenderSystem.setShaderTexture(2, this.lightTextureLocation);
        this.minecraft.getTextureManager().bindForSetup(this.lightTextureLocation);
        RenderSystem.texParameter(3553, 10241, 9729);
        RenderSystem.texParameter(3553, 10240, 9729);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private float getDarknessGamma(float p_234320_) {
        if (this.minecraft.player.hasEffect(MobEffects.DARKNESS)) {
            MobEffectInstance mobeffectinstance = this.minecraft.player.getEffect(MobEffects.DARKNESS);
            if (mobeffectinstance != null && mobeffectinstance.getFactorData().isPresent()) {
                return mobeffectinstance.getFactorData().get().getFactor(this.minecraft.player, p_234320_);
            }
        }

        return 0.0F;
    }

    private float calculateDarknessScale(LivingEntity p_234313_, float p_234314_, float p_234315_) {
        float f = 0.45F * p_234314_;
        return Math.max(0.0F, Mth.cos(((float) p_234313_.tickCount - p_234315_) * (float) Math.PI * 0.025F) * f);
    }

    public void updateLightTexture(float pPartialTicks) {
        if (this.updateLightTexture) {
            this.updateLightTexture = false;
            this.minecraft.getProfiler().push("lightTex");
            ClientLevel clientlevel = this.minecraft.level;
            if (clientlevel != null) {
                float f = clientlevel.getSkyDarken(1.0F);
                float f1;
                if (clientlevel.getSkyFlashTime() > 0) {
                    f1 = 1.0F;
                } else {
                    f1 = f * 0.95F + 0.05F;
                }

                float f2 = this.minecraft.options.darknessEffectScale().get().floatValue();
                float f3 = this.getDarknessGamma(pPartialTicks) * f2;
                float f4 = this.calculateDarknessScale(this.minecraft.player, f3, pPartialTicks) * f2;
                float f6 = this.minecraft.player.getWaterVision();
                float f5;
                if (this.minecraft.player.hasEffect(MobEffects.NIGHT_VISION)) {
                    f5 = GameRenderer.getNightVisionScale(this.minecraft.player, pPartialTicks);
                } else if (f6 > 0.0F && this.minecraft.player.hasEffect(MobEffects.CONDUIT_POWER)) {
                    f5 = f6;
                } else {
                    f5 = 0.0F;
                }

                float skyRG = f * (1.0F - 0.35F) + 1.0F * 0.35F;
                float skyB = 1.0F * (1.0F - 0.35F) + 1.0F * 0.35F;
                float f7 = this.blockLightRedFlicker + 1.5F;

                for (int i = 0; i < 16; ++i) {
                    for (int j = 0; j < 16; ++j) {
                        float f8 = getBrightness(clientlevel.dimensionType(), i) * f1;
                        float f9 = getBrightness(clientlevel.dimensionType(), j) * f7;
                        float f10 = f9 * ((f9 * 0.6F + 0.4F) * 0.6F + 0.4F);
                        float f11 = f9 * (f9 * f9 * 0.6F + 0.4F);
                        float red = f9, green = f10, blue = f11;
                        boolean flag = clientlevel.effects().forceBrightLightmap();
                        if (flag) {
                            red = Mth.clamp(blend(red, 0.99F, 0.25F), 0.0F, 1.0F);
                            green = Mth.clamp(blend(green, 1.12F, 0.25F), 0.0F, 1.0F);
                            blue = Mth.clamp(blend(blue, 1.0F, 0.25F), 0.0F, 1.0F);
                        } else {
                            red += skyRG * f8;
                            green += skyRG * f8;
                            blue += skyB * f8;
                            red = blend(red, 0.75F, 0.04F);
                            green = blend(green, 0.75F, 0.04F);
                            blue = blend(blue, 0.75F, 0.04F);
                            if (this.renderer.getDarkenWorldAmount(pPartialTicks) > 0.0F) {
                                float f12 = this.renderer.getDarkenWorldAmount(pPartialTicks);
                                red = blend(red, red * 0.7F, f12);
                                green = blend(green, green * 0.6F, f12);
                                blue = blend(blue, blue * 0.6F, f12);
                            }
                        }

                        if (f5 > 0.0F) {
                            float f13 = Math.max(red, Math.max(green, blue));
                            if (f13 < 1.0F) {
                                float f15 = 1.0F / f13;
                                red = blend(red, red * f15, f5);
                                green = blend(green, green * f15, f5);
                                blue = blend(blue, blue * f15, f5);
                            }
                        }

                        if (!flag) {
                            if (f4 > 0.0F) {
                                red += -f4;
                                green += -f4;
                                blue += -f4;
                            }

                            red = Mth.clamp(red, 0.0F, 1.0F);
                            green = Mth.clamp(green, 0.0F, 1.0F);
                            blue = Mth.clamp(blue, 0.0F, 1.0F);
                        }

                        float f14 = this.minecraft.options.gamma().get().floatValue();
                        float gamma = Math.max(0.0F, f14 - f3);
                        red = blend(red, this.notGamma(red), gamma);
                        green = blend(green, this.notGamma(green), gamma);
                        blue = blend(blue, this.notGamma(blue), gamma);
                        red = Mth.clamp(blend(red, 0.75F, 0.04F), 0.0F, 1.0F) * 255.0F;
                        green = Mth.clamp(blend(green, 0.75F, 0.04F), 0.0F, 1.0F) * 255.0F;
                        blue = Mth.clamp(blend(blue, 0.75F, 0.04F), 0.0F, 1.0F) * 255.0F;
                        int j1 = 255;
                        int k = (int) red;
                        int l = (int) green;
                        int i1 = (int) blue;
                        this.lightPixels.setPixelRGBA(j, i, -16777216 | i1 << 16 | l << 8 | k);
                    }
                }

                this.lightTexture.upload();
                this.minecraft.getProfiler().pop();
            }
        }
    }

    private float notGamma(float p_109893_) {
        float f = 1.0F - p_109893_;
        return 1.0F - f * f * f * f;
    }

    private static float blend(float from, float to, float delta) {
        // Vector3f.lerp, deliberately not Mth.lerp (different float rounding).
        return from * (1.0F - delta) + to * delta;
    }

    public static float getBrightness(DimensionType pDimensionType, int pLightLevel) {
        float f = (float) pLightLevel / 15.0F;
        float f1 = f / (4.0F - 3.0F * f);
        return Mth.lerp(pDimensionType.ambientLight(), f1, 1.0F);
    }

    public static int pack(int pBlockLight, int pSkyLight) {
        return pBlockLight << 4 | pSkyLight << 20;
    }

    public static int block(int pPackedLight) {
        return pPackedLight >> 4 & '\uffff';
    }

    public static int sky(int pPackedLight) {
        return pPackedLight >> 20 & '\uffff';
    }
}
