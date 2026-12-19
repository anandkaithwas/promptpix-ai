# Aurix.Photos release builds use the Android default optimized R8 rules.
# Add narrowly scoped keep rules only when verified reflection/JNI contracts require them.
# Never add broad keep-all rules: they defeat obfuscation and code shrinking.

# jni_bridge.cpp looks this callback up by name.
-keepclassmembers class * implements com.promptpix.ai.NativeDiffusion$Listener {
    public void onProgress(java.lang.String, long, long);
}
