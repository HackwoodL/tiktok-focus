# Keep Xposed entry class and module package intact for LSPosed loading
-keep class io.github.hackwoodl.tiktokfocus.HookEntry { *; }
-keep class io.github.hackwoodl.tiktokfocus.** { *; }

# Xposed API is compileOnly and provided by the framework at runtime
-dontwarn de.robv.android.xposed.**
-keep class de.robv.android.xposed.** { *; }
