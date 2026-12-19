# CI Report — e1f4170f

**Status:** `TEST_FAILURE`

## Engine unit tests (JUnit XML)
```
(no test result XML found)
```

## APK
- `app/build/outputs/apk/debug/app-debug.apk` (13777255 bytes)
- SHA-256: `afb8571814f27392babdfbfa32c1adc585e1b330d387323021c7bdc6528a84a2`

## lint.log — root error
```
> Task :app:extractProguardFiles
> Task :app:processDebugManifestForPackage
> Task :app:preDebugUnitTestBuild UP-TO-DATE
> Task :app:mergeDebugResources
> Task :app:processDebugResources
> Task :app:compileDebugKotlin
> Task :app:compileDebugJavaWithJavac NO-SOURCE
> Task :app:bundleDebugClassesToCompileJar
> Task :app:generateDebugLintReportModel
> Task :app:generateDebugAndroidTestLintModel
> Task :app:generateDebugUnitTestLintModel
> Task :app:lintAnalyzeDebugAndroidTest
> Task :app:lintAnalyzeDebugUnitTest
> Task :app:lintAnalyzeDebug

> Task :app:lintReportDebug
Wrote HTML report to file:///home/runner/work/Maverick-2/Maverick-2/app/build/reports/lint-results-debug.html
Wrote SARIF report to file:///home/runner/work/Maverick-2/Maverick-2/app/build/reports/lint-results-debug.sarif

> Task :app:lintDebug
gradle/actions: Writing build results to /home/runner/work/_temp/.gradle-actions/build-results/lint-1797715145227.json

BUILD SUCCESSFUL in 51s
29 actionable tasks: 27 executed, 2 up-to-date
Consider enabling configuration cache to speed up this build: https://docs.gradle.org/9.9.4/userguide/configuration_cache_enabling.html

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

> Task :app:stripDebugDebugSymbols
Unable to strip the following libraries, packaging them as they are: libandroidx.graphics.path.so. Run with --info option to learn more.

> Task :app:writeDebugSigningConfigVersions
> Task :app:packageDebug
> Task :app:createDebugApkListingFileRedirect
> Task :app:assembleDebug
gradle/actions: Writing build results to /home/runner/work/_temp/.gradle-actions/build-results/assemble-1797715197188.json

BUILD SUCCESSFUL in 57s
38 actionable tasks: 19 executed, 19 up-to-date
Consider enabling configuration cache to speed up this build: https://docs.gradle.org/9.9.4/userguide/configuration_cache_enabling.html

```

## test.log — root error
```
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/HttpTransport.kt:40:9 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/HttpTransport.kt:41:9 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/OkHttpTransport.kt:139:17 Unused return value of 'runCatching'. It was coerced to 'Unit' due to a functional parameter type.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SegmentedDownloader.kt:151:13 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SegmentedDownloader.kt:290:13 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SegmentedDownloader.kt:291:13 Unused return value of 'runCatching'.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/RangeDispatcher.kt:93:50 Smart cast to 'Any' is impossible, because 'etag' is a mutable property that could be mutated concurrently.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/RangeDispatcher.kt:102:50 Smart cast to 'Any' is impossible, because 'etag' is a mutable property that could be mutated concurrently.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/SegmentedDownloaderTest.kt:79:61 Expression 'requestCount' of type 'Int' cannot be invoked as a function. Function 'invoke()' is not found.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/SegmentedDownloaderTest.kt:80:20 Expression 'requestCount' of type 'Int' cannot be invoked as a function. Function 'invoke()' is not found.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/SegmentedDownloaderTest.kt:80:35 'operator' modifier is required on 'fun <T> Comparable<T>.compareTo(other: T): Int'.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/SegmentedDownloaderTest.kt:108:23 Expression 'requestCount' of type 'Int' cannot be invoked as a function. Function 'invoke()' is not found.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/SegmentedDownloaderTest.kt:157:27 Expression 'requestCount' of type 'Int' cannot be invoked as a function. Function 'invoke()' is not found.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/SegmentedDownloaderTest.kt:157:42 'operator' modifier is required on 'fun <T> Comparable<T>.compareTo(other: T): Int'.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/SegmentedDownloaderTest.kt:175:32 Expression 'requestCount' of type 'Int' cannot be invoked as a function. Function 'invoke()' is not found.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/SegmentedDownloaderTest.kt:255:32 Expression 'requestCount' of type 'Int' cannot be invoked as a function. Function 'invoke()' is not found.

```
