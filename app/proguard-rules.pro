# Keep proot / native helpers
-keep class com.trooplabs.trenchcoat.linux.** { *; }
-keepclassmembers class com.trooplabs.trenchcoat.linux.** { *; }

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.trooplabs.trenchcoat.** {
    *** Companion;
}
-keepclasseswithmembers class com.trooplabs.trenchcoat.** {
    kotlinx.serialization.KSerializer serializer(...);
}
