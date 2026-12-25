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
