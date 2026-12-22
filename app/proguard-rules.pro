# Pertahankan seluruh metode JNI di nativebridge agar tidak dihapus/diubah namanya oleh R8 pada build Release.
-keepclasseswithmembernames class * {
    native <methods>;
}

-keep class id.impura.inkora.nativebridge.** { *; }
