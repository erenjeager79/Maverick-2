# CI Report — 2d42eb4e

**Status:** `BUILD_FAILURE`

## Engine unit tests (JUnit XML)
```
tests=18 failures=0 errors=0 skipped=0
```

## APK
- (no APK produced)

## lint.log — root error
```
e: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:168:50 Unresolved reference 'getText' on receiver of type 'Clipboard'.

```

## build.log — root error
```
e: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:168:50 Unresolved reference 'getText' on receiver of type 'Clipboard'.

```

## test.log — root error
```
Here are the highlights of this release:
 - Performance improvements for Kotlin DSL compilation
 - Test filtering for non-method JUnit Platform tests
 - Wrapper settings preserved on upgrade
 - Predefined groups in the Problems API

For more details see https://docs.gradle.org/9.9.4/release-notes.html

Starting a Gradle Daemon (subsequent builds will be faster)
> Task :engine:checkKotlinGradlePluginConfigurationErrors SKIPPED
> Task :engine:processResources NO-SOURCE
> Task :engine:processTestResources NO-SOURCE
> Task :engine:compileKotlin
> Task :engine:compileJava NO-SOURCE
> Task :engine:classes UP-TO-DATE
> Task :engine:jar
> Task :engine:compileTestKotlin
> Task :engine:compileTestJava NO-SOURCE
> Task :engine:testClasses UP-TO-DATE
> Task :engine:test
gradle/actions: Writing build results to /home/runner/work/_temp/.gradle-actions/build-results/unit-1797708017897.json

BUILD SUCCESSFUL in 49s
4 actionable tasks: 4 executed
Consider enabling configuration cache to speed up this build: https://docs.gradle.org/9.9.4/userguide/configuration_cache_enabling.html

```
