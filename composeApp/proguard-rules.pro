# ONE Android Release R8 / ProGuard 规则
# ------------------------------------------------------------------

# 保留泛型签名、注解与行号（便于结合 mapping.txt 还原堆栈，并确保 Ktor / kotlinx.serialization 正常）
-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile

# 保留所有 JNI native 方法名
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# 应用自身组件与推送入口（Manifest / 服务端弹窗类名引用）
-keep class com.lensen.one.OneApp { *; }
-keep class com.lensen.one.MainActivity { *; }
-keep class com.lensen.one.push.EmasMessageReceiver { *; }
-keep class com.lensen.one.push.PushPopupActivity { *; }
-keep class com.lensen.one.push.BootReceiver { *; }
-keep class com.lensen.one.push.PushConnectionService { *; }
-keep class com.lensen.one.push.NotificationTrampolineActivity { *; }

# kotlinx.serialization（兜底保护，防止 R8 优化掉泛型/Companion.serializer()）
-keep,includedescriptorclasses class com.lensen.one.data.**$$serializer { *; }
-keepclassmembers class com.lensen.one.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.lensen.one.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.lensen.one.data.**$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class ** {
    public static ** Companion;
}
-keepclassmembers class <1>$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}

# 阿里云 EMAS 移动推送 SDK 及底层通信/SPI 组件（防反射与 JNI 崩溃）
-keep class sun.misc.Unsafe { *; }
-dontwarn sun.misc.Unsafe
-keep class com.alibaba.sdk.android.** { *; }
-keep class com.alibaba.mtl.** { *; }
-keep class com.taobao.** { *; }
-keep class com.alipay.** { *; }
-keep class com.ut.** { *; }
-keep class com.ta.** { *; }
-keep class org.android.agoo.** { *; }
-keep class org.android.spdy.** { *; }
-keep class anet.** { *; }
-keep class anetwork.** { *; }
-keep class mtopsdk.** { *; }
-dontwarn com.alibaba.**
-dontwarn com.taobao.**
-dontwarn com.ut.**
-dontwarn com.ta.**
-dontwarn org.android.**
-dontwarn anet.**
-dontwarn anetwork.**
-dontwarn mtopsdk.**

# VendorPush 通过反射调用的厂商通道注册类（按需打入）
-keep class com.alibaba.sdk.android.push.huawei.** { *; }
-keep class com.alibaba.sdk.android.push.HonorRegister { *; }
-keep class com.alibaba.sdk.android.push.register.** { *; }
-keep class com.xiaomi.** { *; }
-keep class com.huawei.hms.** { *; }
-keep class com.hihonor.push.** { *; }
-keep class com.heytap.msp.** { *; }
-keep class com.vivo.push.** { *; }
-dontwarn com.xiaomi.**
-dontwarn com.huawei.**
-dontwarn com.hihonor.**
-dontwarn com.heytap.**
-dontwarn com.vivo.**
-dontwarn com.meizu.**

# JNA / OkHttp / Ktor 可选平台引用
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-dontwarn com.sun.jna.**
-dontwarn java.awt.**
-dontwarn javax.annotation.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
