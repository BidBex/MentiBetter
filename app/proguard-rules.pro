# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.answerai.** {
    *** Companion;
}
-keepclasseswithmembers class com.answerai.** {
    kotlinx.serialization.KSerializer serializer(...);
}
# OkHttp optional deps
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
