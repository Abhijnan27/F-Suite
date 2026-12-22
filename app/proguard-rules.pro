# Keep Compose, CameraX & Google ML Kit Document Scanner classes intact
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn org.slf4j.**
