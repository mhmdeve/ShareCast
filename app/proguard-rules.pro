# ShareCast release rules.
# Keep app classes: accessibility service and activities are referenced
# from the manifest / system, and the HTTP layer uses org.json by name.
-keep class com.mhmdeve.fileserver.** { *; }
-keep class com.google.zxing.** { *; }
-keepattributes Signature
-keepattributes *Annotation*

# R8 full mode: don't fail on optional/missing references from libraries.
-dontwarn kotlin.**
-dontwarn androidx.**
-dontwarn com.google.android.material.**
-dontwarn com.google.zxing.**
-dontwarn org.json.**
-ignorewarnings
