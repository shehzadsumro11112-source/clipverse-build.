# ClipVerse release rules (added to in later phases: Firebase, Media3 etc. ship their own consumer rules).
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# Keep our data classes (Firestore / JSON mapping stays safe).
-keep class com.clipverse.app.data.model.** { *; }
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
