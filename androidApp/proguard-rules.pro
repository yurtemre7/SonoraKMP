# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class **$$serializer { *; }
# jaudiotagger uses reflection and optional desktop classes
-keep class org.jaudiotagger.** { *; }
-dontwarn org.jaudiotagger.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.swing.**
# Ktor / OkHttp
-dontwarn org.slf4j.**
-dontwarn io.ktor.**
# Media3 FFmpeg decoder extension: created reflectively by DefaultRenderersFactory, JNI calls back into these classes
-keep class androidx.media3.decoder.ffmpeg.** { *; }
