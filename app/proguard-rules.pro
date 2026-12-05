# Keep Room entities & kotlinx.serialization models
-keep class com.personal.vehicleledger.data.db.** { *; }
-keep class com.pvl.domain.** { *; }
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepclassmembers,allowobfuscation class * {
    @kotlinx.serialization.Serializable <fields>;
}
