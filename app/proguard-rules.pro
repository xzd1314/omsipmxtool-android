# Release hardening: shrink, rename and repackage everything that is not
# touched by reflection. Keep only the framework entry points R8 cannot see.
-repackageclasses 'o'
-obfuscationdictionary 'obfuscation-dictionary.txt'
-classobfuscationdictionary 'obfuscation-dictionary.txt'
-allowaccessmodification
-mergeinterfacesaggressively

-keep class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}
-keep class * extends androidx.lifecycle.AndroidViewModel {
    <init>(...);
}
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
-keepattributes Signature,InnerClasses,EnclosingMethod

# JNI 入口必须保留类名与方法名，否则 System.loadLibrary 后找不到符号
-keep class top.xzd1314.omsimod.core.Native {
    native <methods>;
}

# Silence annotations R8 cannot resolve.
-dontwarn org.jetbrains.annotations.**
-dontwarn kotlinx.coroutines.**

# Drop verbose logging from release builds.
-assumenosideeffects class android.util.Log {
    public static *** v(...);
    public static *** d(...);
    public static *** i(...);
}
