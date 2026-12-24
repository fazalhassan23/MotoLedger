# Keep Room database, DAOs, and entities
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class com.personal.vehicleledger.data.db.** { *; }

# Keep domain models, preferences, backup codecs, and provider DTOs
-keep class com.pvl.domain.** { *; }
-keep class com.personal.vehicleledger.data.** { *; }
-keep class com.personal.vehicleledger.importexport.** { *; }
-keep class com.personal.vehicleledger.providers.** { *; }

# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class com.personal.vehicleledger.**$$serializer { *; }
-keep,includedescriptorclasses class com.pvl.domain.**$$serializer { *; }
-keepclassmembers class com.personal.vehicleledger.** {
    *** Companion;
}
-keepclassmembers class com.pvl.domain.** {
    *** Companion;
}
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers,allowobfuscation class * {
    @kotlinx.serialization.Serializable <fields>;
}

# BouncyCastle SCrypt / AES-256-GCM
-keep class org.bouncycastle.crypto.** { *; }
-dontwarn org.bouncycastle.**

# ML Kit Text Recognition & Play Services Location
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# Tesseract (fdroid flavor) is called from native code
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }

# WorkManager, Glance AppWidgets, Android Auto, TileService & Tracking Services
-keep class * extends androidx.work.ListenableWorker { public <init>(...); }
-keep class com.personal.vehicleledger.widgets.** { *; }
-keep class com.personal.vehicleledger.car.** { *; }
-keep class com.personal.vehicleledger.tracking.** { *; }
