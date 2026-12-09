# Glide
-keep public class * implements com.bumptech.glide.module.GlideModule
-keep class * extends com.bumptech.glide.module.AppGlideModule { <init>(...); }
-dontwarn com.bumptech.glide.**
# Reflection used to collapse the Android notification shade
-keep class android.app.StatusBarManager { *; }
