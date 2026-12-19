# CI Report — 1d9140fd

**Status:** `BUILD_FAILURE`

## Engine unit tests (JUnit XML)
```
(no test result XML found)
```

## APK
- (no APK produced)

## lint.log — root error
```
What went wrong:
Execution failed for task ':app:checkDebugAarMetadata' (registered by plugin 'com.android.internal.application').
> A failure occurred while executing com.android.build.gradle.internal.tasks.CheckAarMetadataWorkAction
   > 14 issues were found when checking AAR metadata:
     
       1.  Dependency 'androidx.compose.material3:material3-ripple-android:1.5.0' requires libraries and applications that
           depend on it to compile against version 37 or later of the
           Android APIs.
     
           :app is currently compiled against android-36.
     
           Recommended action: Update this project to use a newer compileSdk
           of at least 37, for example 37.2.
     
           Note that updating a library or application's compileSdk (which
           allows newer APIs to be used) can be done separately from updating
           targetSdk (which opts the app in to new runtime behavior) and
           minSdk (which determines which devices the app can be installed
           on).
     
       2.  Dependency 'androidx.compose.material3:material3-android:1.5.0' requires libraries and applications that
           depend on it to compile against version 37 or later of the
           Android APIs.
     
           :app is currently compiled against android-36.
     
           Recommended action: Update this project to use a newer compileSdk
           of at least 37, for example 37.2.
     
           Note that updating a library or application's compileSdk (which
           allows newer APIs to be used) can be done separately from updating
           targetSdk (which opts the app in to new runtime behavior) and
           minSdk (which determines which devices the app can be installed
           on).
     
       3.  Dependency 'androidx.compose.animation:animation-core-android:1.13.1' requires libraries and applications that
           depend on it to compile against version 37 or later of the
           Android APIs.
     
           :app is currently compiled against android-36.
     
           Recommended action: Update this project to use a newer compileSdk
           of at least 37, for example 37.2.
     
           Note that updating a library or application's compileSdk (which
           allows newer APIs to be used) can be done separately from updating
           targetSdk (which opts the app in to new runtime behavior) and
           minSdk (which determines which devices the app can be installed
           on).
     
       4.  Dependency 'androidx.compose.animation:animation-android:1.13.1' requires libraries and applications that
           depend on it to compile against version 37.1 or later of the
           Android APIs.
     
           :app is currently compiled against android-36.
     
           Recommended action: Update this project to use a newer compileSdk
           of at least 37.1, for example 37.2.
     
           Note that updating a library or application's compileSdk (which
       
```

## build.log — root error
```
w: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/DownloadViewModel.kt:54:30 Cannot access class 'okhttp3.OkHttpClient' in the parameter type when a default value of that parameter is in use. This may cause problems in cases such as when this type is based on an inline class. Check the module classpath for missing or conflicting dependencies.
w: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:113:21 'val LocalClipboardManager: ProvidableCompositionLocal<ClipboardManager>' is deprecated. Use LocalClipboard instead which supports suspend functions.
w: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:364:5 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:379:5 Unused return value of 'runCatching'.

```

## test.log — root error
```
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SingleStreamDownloader.kt:101:21 Elvis operator (?:) always returns the left operand of non-nullable type 'ResponseBody'.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/SingleStreamDownloaderTest.kt:233:38 'fun launch(context: CoroutineContext = ..., start: CoroutineStart = ..., block: suspend CoroutineScope.() -> Unit): Job' is deprecated. 'launch' can not be called without the corresponding coroutine scope. Consider wrapping 'launch' in 'coroutineScope { }', using 'runBlocking { }', or using some other 'CoroutineScope'.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/SingleStreamDownloaderTest.kt:240:13 Unresolved reference 'cancelAndJoin' on receiver of type 'Job'.

```
