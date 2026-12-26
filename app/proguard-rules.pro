# Keep Compose, CameraX & Google ML Kit Document Scanner classes intact
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}
-keep class com.google.mlkit.** { *; }
-keep class org.tensorflow.lite.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn org.tensorflow.lite.**
-dontwarn com.google.ai.edge.litert.**
-dontwarn com.tom_roush.pdfbox.**
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
