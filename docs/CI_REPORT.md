# CI Report — c252f2ce

**Status:** `TEST_FAILURE`

## Engine unit tests (JUnit XML)
```
tests=18 failures=2 errors=0 skipped=0
failed:
  - com.fluxengine.engine.UrlValidatorTest#blank or root urls fall back to default name
  - com.fluxengine.engine.SingleStreamDownloaderTest#truncated response fails and leaves no published file
```

## APK
- `app/build/outputs/apk/debug/app-debug.apk` (13744487 bytes)
- SHA-256: `ce66db1d973329fe95b510a0843ccb34d16430d98c8937b4d5853dbd184e4fd1`

## lint.log — root error
```
w: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/DownloadViewModel.kt:54:30 Cannot access class 'okhttp3.OkHttpClient' in the parameter type when a default value of that parameter is in use. This may cause problems in cases such as when this type is based on an inline class. Check the module classpath for missing or conflicting dependencies.
w: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:113:21 'val LocalClipboardManager: ProvidableCompositionLocal<ClipboardManager>' is deprecated. Use LocalClipboard instead which supports suspend functions.
w: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:364:5 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:379:5 Unused return value of 'runCatching'.

```

## build.log — root error
```
> Task :app:extractDeepLinksDebug UP-TO-DATE
> Task :app:processDebugMainManifest UP-TO-DATE
> Task :app:processDebugManifest UP-TO-DATE
> Task :app:processDebugManifestForPackage UP-TO-DATE
> Task :app:mergeLibDexDebug
> Task :app:processDebugResources UP-TO-DATE
> Task :app:dexBuilderDebug
> Task :app:mergeDebugJniLibFolders
> Task :app:mergeProjectDexDebug
> Task :app:mergeDebugNativeLibs
> Task :app:validateSigningDebug
> Task :app:writeDebugAppMetadata
> Task :app:writeDebugSigningConfigVersions

> Task :app:stripDebugDebugSymbols
Unable to strip the following libraries, packaging them as they are: libandroidx.graphics.path.so. Run with --info option to learn more.

> Task :app:packageDebug
> Task :app:createDebugApkListingFileRedirect
> Task :app:assembleDebug
gradle/actions: Writing build results to /home/runner/work/_temp/.gradle-actions/build-results/assemble-1797707590888.json

BUILD SUCCESSFUL in 45s
38 actionable tasks: 19 executed, 19 up-to-date
Consider enabling configuration cache to speed up this build: https://docs.gradle.org/9.9.4/userguide/configuration_cache_enabling.html

```

## test.log — root error
```
What went wrong:
Execution failed for task ':engine:test'.
> There were failing tests. See the report at: file:///home/runner/work/Maverick-2/Maverick-2/engine/build/reports/tests/test/index.html

```
