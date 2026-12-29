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

# The player looks these two up by their names as soon as the preview has effects (the 9:16 shape of a new project, filters, transitions ...).
# Media3's own rule for them (1.8.1) names the methods but forgets the constructor, so R8 took it away: in the Play build the picture of the
# Pro Editor never started and Play did nothing (NoSuchMethodException: DefaultVideoFrameProcessor$Factory$Builder.<init>). A user's play report, 29 December 2026.
-keep class androidx.media3.effect.DefaultVideoFrameProcessor$Factory$Builder {
  public <init>();
  public androidx.media3.effect.DefaultVideoFrameProcessor$Factory build();
  public androidx.media3.effect.DefaultVideoFrameProcessor$Factory$Builder setEnableReplayableCache(boolean);
}
-keep class androidx.media3.effect.SingleInputVideoGraph$Factory { public <init>(...); }
