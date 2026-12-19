# CI Report — 6ce798a4

**Status:** `TEST_FAILURE`

## Engine unit tests (JUnit XML)
```
(no test result XML found)
```

## APK
- `app/build/outputs/apk/debug/app-debug.apk` (13760871 bytes)
- SHA-256: `6de7bb3cf8e6b287b15cb9b1d729e76ad8a8b0743887f362b1681b9c8e89a675`

## lint.log — root error
```
> Task :app:extractProguardFiles
> Task :app:preDebugUnitTestBuild UP-TO-DATE
> Task :app:processDebugManifestForPackage
> Task :app:mergeDebugResources
> Task :app:processDebugResources
> Task :app:compileDebugKotlin
> Task :app:compileDebugJavaWithJavac NO-SOURCE
> Task :app:bundleDebugClassesToCompileJar
> Task :app:generateDebugLintReportModel
> Task :app:generateDebugAndroidTestLintModel
> Task :app:generateDebugUnitTestLintModel
> Task :app:lintAnalyzeDebugUnitTest
> Task :app:lintAnalyzeDebugAndroidTest
> Task :app:lintAnalyzeDebug

> Task :app:lintReportDebug
Wrote HTML report to file:///home/runner/work/Maverick-2/Maverick-2/app/build/reports/lint-results-debug.html
Wrote SARIF report to file:///home/runner/work/Maverick-2/Maverick-2/app/build/reports/lint-results-debug.sarif

> Task :app:lintDebug
gradle/actions: Writing build results to /home/runner/work/_temp/.gradle-actions/build-results/lint-1797712855253.json

BUILD SUCCESSFUL in 44s
29 actionable tasks: 27 executed, 2 up-to-date
Consider enabling configuration cache to speed up this build: https://docs.gradle.org/9.9.4/userguide/configuration_cache_enabling.html

```

## build.log — root error
```
> Task :app:extractDeepLinksDebug UP-TO-DATE
> Task :app:processDebugMainManifest UP-TO-DATE
> Task :app:processDebugManifest UP-TO-DATE
> Task :app:processDebugManifestForPackage UP-TO-DATE
> Task :app:processDebugResources UP-TO-DATE
> Task :app:mergeLibDexDebug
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
gradle/actions: Writing build results to /home/runner/work/_temp/.gradle-actions/build-results/assemble-1797712900151.json

BUILD SUCCESSFUL in 43s
38 actionable tasks: 19 executed, 19 up-to-date
Consider enabling configuration cache to speed up this build: https://docs.gradle.org/9.9.4/userguide/configuration_cache_enabling.html

```

## test.log — root error
```
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/SingleStreamDownloaderTest.kt:133:26 Argument type mismatch: actual type is 'ResponseMetadata', but 'DownloadProgress' was expected.

```
