# Keep Room entities/DAOs and Kotlin serialization metadata
-keepattributes *Annotation*,InnerClasses,EnclosingMethod
-keepclassmembers class com.hissab.app.data.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-dontwarn okhttp3.**
