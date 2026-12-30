# SPDX-License-Identifier: GPL-3.0-or-later
# R8 shrink / optimize / obfuscate rules for Tenaya Remote.
# AndroidManifest.xml entry points are also auto-kept via aapt2 --proguard.

-allowaccessmodification
-repackageclasses ''
-mergeinterfacesaggressively
-overloadaggressively

# Explicitly keep Android component entry points
-keep public class tenaya.korg1ch.remote.MainActivity
-keep public class tenaya.korg1ch.remote.RemoteCommandActivity
-keep public class tenaya.korg1ch.remote.RemoteCommandReceiver
-keep public class tenaya.korg1ch.remote.RemoteTileService
-keep public class tenaya.korg1ch.remote.TvControlsService
-keep public class tenaya.korg1ch.remote.RemoteWidgetProvider
-keep public class tenaya.korg1ch.remote.UpdateFileProvider

# Keep API-34 isolated InputConnection subclass boundary safe for minSdk 21 ART verifier
-keep class tenaya.korg1ch.remote.ui.LiveRemoteEditText$Api34RemoteInputConnection

# Strip verbose/debug/info logs in release builds (keep Log.w / Log.e)
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# API-level guarded Android framework classes (runtime-checked via Build.VERSION.SDK_INT)
-dontwarn android.os.VibrationEffect
-dontwarn android.service.controls.**
-dontwarn android.view.WindowInsetsController
-dontwarn android.view.WindowInsets
-dontwarn android.view.inputmethod.**
-dontwarn android.net.nsd.**
-dontwarn android.app.PendingIntent
-dontwarn android.service.quicksettings.**
