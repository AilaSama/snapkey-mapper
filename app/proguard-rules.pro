# Shizuku API & Provider (AIDL Binder stubs + reflection on Shizuku.newProcess)
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.server.** { *; }
-keep interface moe.shizuku.server.** { *; }
-dontwarn rikka.shizuku.**
-dontwarn moe.shizuku.**

# Full-edition wireless ADB dependencies (Conscrypt JNI, libadb-android, sun-security X.509 OIDMap reflection)
-keep class org.conscrypt.** { *; }
-dontwarn org.conscrypt.**
-keep class io.github.muntashirakon.adb.** { *; }
-dontwarn io.github.muntashirakon.adb.**
-keep class android.sun.security.x509.** { *; }
-keep class android.sun.security.util.** { *; }
-dontwarn android.sun.**
-dontwarn sun.**
