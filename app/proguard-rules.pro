# Proguard rules for ShortsGuard Release
-keep class com.shortsguard.app.** { *; }
-keepclassmembers class com.shortsguard.app.** { *; }
-keep class com.shortsguard.app.databinding.** { *; }
-dontwarn android.view.accessibility.**
