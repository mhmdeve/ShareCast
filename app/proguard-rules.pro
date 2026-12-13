# ShareCast release rules.
# Keep app classes: accessibility service and activities are referenced
# from the manifest / system, and the HTTP layer uses org.json by name.
-keep class com.mhmdeve.fileserver.** { *; }
-keepattributes Signature
-keepattributes *Annotation*
