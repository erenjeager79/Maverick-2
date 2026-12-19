# CI Report — af48aeaf

**Status:** `SUCCESS`

## Engine unit tests (JUnit XML)
```
tests=60 failures=0 errors=0 skipped=0
```

## APK
- `app/build/outputs/apk/debug/app-debug.apk` (13777255 bytes)
- SHA-256: `e9e187489c7ccfff3a02f204355b5b431c0f6111dc1f01b071010631e53d383a`

## lint.log — root error
```
> Task :app:preDebugAndroidTestBuild SKIPPED
> Task :app:extractProguardFiles
> Task :app:preDebugUnitTestBuild UP-TO-DATE
> Task :app:processDebugManifestForPackage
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
gradle/actions: Writing build results to /home/runner/work/_temp/.gradle-actions/build-results/lint-1797716619481.json

BUILD SUCCESSFUL in 41s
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
gradle/actions: Writing build results to /home/runner/work/_temp/.gradle-actions/build-results/assemble-1797716661208.json

BUILD SUCCESSFUL in 43s
38 actionable tasks: 19 executed, 19 up-to-date
Consider enabling configuration cache to speed up this build: https://docs.gradle.org/9.9.4/userguide/configuration_cache_enabling.html

```

## Benchmark results
```
== Checkpoint C: segmented vs single-stream (throttled) ==
payloadBytes=4194304 throttle=262144B/100ms
serialMs=1534 workers=1
parallelMs=348 workers=4 probeWindow=1048576
speedup=4.41x
```
