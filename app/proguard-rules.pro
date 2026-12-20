# WayWake R8/ProGuard rules (AGPL-3.0-or-later)

# --- General attributes -------------------------------------------------------
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature
-renamesourcefileattribute SourceFile
-keepattributes SourceFile,LineNumberTable

# --- kotlinx.serialization ----------------------------------------------------
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.waywake.model.**$$serializer { *; }
-keepclassmembers class app.waywake.model.** {
    *** Companion;
}
# Keep serializable model + data classes and their serializers
-keep class app.waywake.model.** { *; }
-keep class app.waywake.data.** { *; }
-keepclasseswithmembers class app.waywake.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class app.waywake.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# --- osmdroid -----------------------------------------------------------------
-keep class org.osmdroid.** { *; }
-keep interface org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# --- Android components (manifest-declared) -----------------------------------
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.app.Service
-keep public class * extends android.service.quicksettings.TileService
-keep public class * extends android.appwidget.AppWidgetProvider
-keep public class * extends android.app.Application
-keep public class * extends android.app.Activity

# --- Parcelable ---------------------------------------------------------------
-keepclassmembers class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator CREATOR;
}
-keep class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator CREATOR;
}

# --- BuildConfig (flavor flags, e.g. ENABLE_IN_APP_UPDATER) -------------------
-keep class app.waywake.BuildConfig { *; }

# --- RemoteViews layout ids used by the home-screen widget ---------------------
-keepclassmembers class app.waywake.R$* {
    public static <fields>;
}
