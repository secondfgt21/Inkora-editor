# Pertahankan seluruh metode JNI di nativebridge agar tidak dihapus/diubah namanya oleh R8 pada build Release.
-keepclasseswithmembernames class * {
    native <methods>;
}

# Pertahankan jembatan JNI beserta seluruh DTO, enum, dan parser hasil native.
-keep class id.impura.inkora.nativebridge.** { *; }

# Pertahankan buffer piksel dan DTO engine yang berinteraksi langsung dengan JNI.
-keep class id.impura.inkora.engine.RgbaBuffer { *; }
-keep class id.impura.inkora.engine.PremultipliedRgbaBuffer { *; }
-keep class id.impura.inkora.engine.WarpRenderResult { *; }
-keep class id.impura.inkora.engine.AutoInkMaskOutput { *; }

# Pertahankan kelas ONNX Runtime Android (JNI & OrtSession) untuk inpainting LaMa offline.
-keep class ai.onnxruntime.** { *; }
