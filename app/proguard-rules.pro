# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile
# ── PhysioLens release (R8) ─────────────────────────────────────────────────
# Readable crash stack traces (upload mapping.txt to Play), without file names.
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Firestore maps these classes by reflection (toObject / set(object)): keep
# their fields, getters/setters and no-arg constructors.
-keep class com.example.physiolens.community.GroupInvitation { *; }
# Pose templates (exercise references, PoseTemplateModels.kt). PoseTemplateJson maps them by
# hand; kept from the dance version, where Firestore mapped them by reflection.
-keep class com.example.physiolens.posedetection.PoseTemplate { *; }
-keep class com.example.physiolens.posedetection.PoseTrack { *; }
-keep class com.example.physiolens.posedetection.PoseFrame { *; }
-keep class com.example.physiolens.posedetection.PoseBounds { *; }
-keep class com.example.physiolens.posedetection.HandTrack { *; }
-keep class com.example.physiolens.posedetection.HandLandmarkFrame { *; }
-keep class com.example.physiolens.posedetection.PoseSelectionPreview { *; }
-keep class com.example.physiolens.posedetection.PoseSelectionCandidate { *; }

# Native-backed ML libraries (JNI looks classes up by name).
-keep class com.google.mediapipe.** { *; }
-keep class org.tensorflow.lite.** { *; }
-dontwarn com.google.mediapipe.**
-dontwarn org.tensorflow.lite.**
-dontwarn com.google.auto.value.**
-dontwarn javax.lang.model.**

# No verbose/debug/info logging in release builds.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
