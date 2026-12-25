# Pro PDF Studio ProGuard Rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# PDFBox-Android & BouncyCastle
-keep class com.tom_roush.** { *; }
-dontwarn com.tom_roush.**
-dontwarn org.bouncycastle.**
-dontwarn org.apache.commons.**

# Room
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**
