package com.mojang.realmsclient.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.net.Proxy;

import javax.annotation.Nullable;

@OnlyIn(Dist.CLIENT)
public class RealmsClientConfig {
    @Nullable private static Proxy proxy;

    @Nullable
    public static Proxy getProxy() {
        return proxy;
    }

    public static void setProxy(Proxy pProxy) {
        if (proxy == null) {
            proxy = pProxy;
        }
    }
}
