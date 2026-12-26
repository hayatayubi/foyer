# The video library's native code looks these up by name, so they can't be renamed or removed.
-keep class org.webrtc.** { *; }
-keep class org.jni_zero.** { *; }

# Only used to build the library, and not shipped with it.
-dontwarn org.jni_zero.JniZeroJni
