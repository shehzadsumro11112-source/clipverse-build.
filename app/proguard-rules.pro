# ClipVerse release rules (added to in later phases: Firebase, Media3 etc. ship their own consumer rules).
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# Keep our data classes (Firestore / JSON mapping stays safe).
-keep class com.clipverse.app.data.model.** { *; }
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Pro editor draft (Gson reads / writes these classes by their field names)
-keep class com.clipverse.app.feature.proeditor.EditorState { *; }
-keep class com.clipverse.app.feature.proeditor.Clip { *; }
-keep class com.clipverse.app.feature.proeditor.ClipKf { *; }
-keep class com.clipverse.app.feature.proeditor.AudioItem { *; }
-keep class com.clipverse.app.feature.proeditor.TextItem { *; }
-keep class com.clipverse.app.feature.proeditor.TextKind { *; }
-keep class com.clipverse.app.feature.proeditor.ImageLayer { *; }
-keep class com.clipverse.app.feature.proeditor.OverlayClip { *; }
-keep class com.clipverse.app.feature.proeditor.OverlayKeyframe { *; }
-keep class com.clipverse.app.feature.proeditor.ProDraft$Wrapper { *; }
-dontwarn com.google.gson.**

# Catch It: the hand finder's native library calls these classes by their names
-keep class org.tensorflow.lite.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-dontwarn org.tensorflow.lite.**
-dontwarn com.google.ai.edge.litert.**

# Media3's Transformer (every export, joining clips, upload preparation) hands around an object of a class that only exists on
# Android 12 and newer (android.media.metrics.LogSessionId). R8 merges classes and then casts to it: NoClassDefFoundError on Android 11
# and older. These classes may be renamed, and removed when nobody uses them, but they must stay as they were written.
-keep,allowobfuscation,allowshrinking class androidx.media3.transformer.** { *; }
