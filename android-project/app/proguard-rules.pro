-keep class io.github.muntashirakon.adb.** { *; }
-dontwarn io.github.muntashirakon.adb.**

-keep class org.conscrypt.** { *; }
-dontwarn org.conscrypt.**

-keepclasseswithmembernames class * {
    native <methods>;
}

-keepclassmembers class com.proxy.injector.** {
    public *;
}
