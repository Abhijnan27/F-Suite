# Keep Compose & CameraX annotations intact
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.slf4j.**
