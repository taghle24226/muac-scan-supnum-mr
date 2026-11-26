# MediaPipe Tasks uses reflection/JNI on its protobuf and native bridges.
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }
-dontwarn com.google.mediapipe.**
-dontwarn com.google.protobuf.**
# ONNX Runtime JNI.
-keep class ai.onnxruntime.** { *; }
# ARCore.
-keep class com.google.ar.core.** { *; }
-dontwarn com.google.ar.core.**
# javax annotations referenced by AutoValue in MediaPipe.
-dontwarn javax.annotation.**
-dontwarn com.google.auto.value.**
# SQLCipher JNI calls back into its Java classes.
-keep class net.zetetic.** { *; }
-dontwarn net.zetetic.**
