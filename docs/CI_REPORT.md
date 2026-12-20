# CI Report — f11ea8c6

**Status:** `TEST_FAILURE`

## Engine unit tests (JUnit XML)
```
tests=97 failures=2 errors=0 skipped=0
failed:
  - com.fluxengine.engine.PersistentDownloadManagerTest#transient failure retries with budget then completes
  - com.fluxengine.engine.ResumeTest#resume after simulated crash continues from persisted ranges
```

## APK
- `app/build/outputs/apk/debug/app-debug.apk` (15171217 bytes)
- SHA-256: `6ce6afd7633afc85a9080c1d6536218d5a4630c62098613c2a7aa4b783b41805`

## lint.log — root error
```
w: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/FluxApp.kt:129:13 Unused return value of 'runCatching'. It was coerced to 'Unit' due to a functional parameter type.

```

## build.log — root error
```
> Task :app:processDebugMainManifest UP-TO-DATE
> Task :app:processDebugManifest UP-TO-DATE
> Task :app:processDebugManifestForPackage UP-TO-DATE
> Task :app:mergeLibDexDebug
> Task :app:processDebugResources UP-TO-DATE
> Task :app:dexBuilderDebug
> Task :app:mergeDebugJniLibFolders
> Task :app:mergeDebugNativeLibs
> Task :app:mergeProjectDexDebug
> Task :app:mergeExtDexDebug
> Task :app:validateSigningDebug
> Task :app:writeDebugAppMetadata
> Task :app:writeDebugSigningConfigVersions

> Task :app:stripDebugDebugSymbols
Unable to strip the following libraries, packaging them as they are: libandroidx.graphics.path.so, libdatastore_shared_counter.so. Run with --info option to learn more.

> Task :app:packageDebug
> Task :app:createDebugApkListingFileRedirect
> Task :app:assembleDebug
gradle/actions: Writing build results to /home/runner/work/_temp/.gradle-actions/build-results/assemble-1797726031166.json

BUILD SUCCESSFUL in 38s
39 actionable tasks: 19 executed, 20 up-to-date
Consider enabling configuration cache to speed up this build: https://docs.gradle.org/9.9.4/userguide/configuration_cache_enabling.html

```

## test.log — root error
```
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/HttpTransport.kt:40:9 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/HttpTransport.kt:41:9 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/InMemoryDownloadStore.kt:54:27 The corresponding parameter in the supertype 'DownloadStore' is named 'segments'. This may cause problems when calling this function with named arguments.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/InMemoryDownloadStore.kt:73:9 Expression is unused.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/OkHttpTransport.kt:139:17 Unused return value of 'runCatching'. It was coerced to 'Unit' due to a functional parameter type.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SegmentedDownloader.kt:188:13 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SegmentedDownloader.kt:475:13 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SegmentedDownloader.kt:476:13 Unused return value of 'runCatching'.

```

## Test failure details
```
PersistentDownloadManagerTest > transient failure retries with budget then completes FAILED
    java.lang.AssertionError: handleFailure retry branch must have run (state=COMPLETED midRetry=0 finalRetry=0 nextRetryAtMs=0 codes=[503, 206, 206, 206, 206, 206, 206, 206, 206, 206, 206, 206, 206, 206, 206, 206, 206, 206] requests=18)
        at org.junit.Assert.fail(Assert.java:89)
        at org.junit.Assert.assertTrue(Assert.java:42)
        at com.fluxengine.engine.PersistentDownloadManagerTest$transient failure retries with budget then completes$1.invokeSuspend(PersistentDownloadManagerTest.kt:236)
        at kotlin.coroutines.jvm.internal.BaseContinuationImpl.resumeWith(ContinuationImpl.kt:34)
        at kotlinx.coroutines.internal.ScopeCoroutine.afterResume(Scopes.kt:35)
        at kotlinx.coroutines.AbstractCoroutine.resumeWith(AbstractCoroutine.kt:101)
        at kotlin.coroutines.jvm.internal.BaseContinuationImpl.resumeWith(ContinuationImpl.kt:47)
        at kotlinx.coroutines.DispatchedTask.run(DispatchedTask.kt:100)
        at kotlinx.coroutines.EventLoopImplBase.processNextEvent(EventLoop.common.kt:256)
        at kotlinx.coroutines.BlockingCoroutine.joinBlocking(Builders.kt:54)
        at kotlinx.coroutines.BuildersKt__BuildersKt.runBlockingImpl(Builders.kt:30)
        at kotlinx.coroutines.BuildersKt.runBlockingImpl(Unknown Source)
        at kotlinx.coroutines.BuildersKt__Builders_concurrentKt.runBlockingK(Builders.concurrent.kt:172)
---
ResumeTest > resume after simulated crash continues from persisted ranges FAILED
    java.lang.AssertionError: got Failed(httpCode=null, message=Durable ranges claim full coverage but .part is missing/short)
        at org.junit.Assert.fail(Assert.java:89)
        at org.junit.Assert.assertTrue(Assert.java:42)
        at com.fluxengine.engine.ResumeTest$resume after simulated crash continues from persisted ranges$1.invokeSuspend(ResumeTest.kt:253)
        at kotlin.coroutines.jvm.internal.BaseContinuationImpl.resumeWith(ContinuationImpl.kt:34)
        at kotlinx.coroutines.DispatchedTask.run(DispatchedTask.kt:100)
        at kotlinx.coroutines.EventLoopImplBase.processNextEvent(EventLoop.common.kt:256)
        at kotlinx.coroutines.BlockingCoroutine.joinBlocking(Builders.kt:54)
        at kotlinx.coroutines.BuildersKt__BuildersKt.runBlockingImpl(Builders.kt:30)
        at kotlinx.coroutines.BuildersKt.runBlockingImpl(Unknown Source)
        at kotlinx.coroutines.BuildersKt__Builders_concurrentKt.runBlockingK(Builders.concurrent.kt:172)
        at kotlinx.coroutines.BuildersKt.runBlockingK(Unknown Source)
        at kotlinx.coroutines.BuildersKt__Builders_concurrentKt.runBlockingK$default(Builders.concurrent.kt:157)
        at kotlinx.coroutines.BuildersKt.runBlockingK$default(Unknown Source)
---
```

## Dependency probe (official maven metadata)
```
== androidx.work work-runtime ==
      <version>2.9.0-beta01</version>
      <version>2.9.0-rc01</version>
      <version>2.9.0</version>
      <version>2.9.1</version>
      <version>2.10.0-alpha01</version>
      <version>2.10.0-alpha02</version>
      <version>2.10.0-alpha03</version>
      <version>2.10.0-alpha04</version>
      <version>2.10.0-beta01</version>
      <version>2.10.0-rc01</version>
      <version>2.10.0</version>
      <version>2.10.1</version>
      <version>2.10.2</version>
      <version>2.10.3</version>
      <version>2.10.4</version>
      <version>2.10.5</version>
      <version>2.11.0-alpha01</version>
      <version>2.11.0-beta01</version>
      <version>2.11.0-rc01</version>
      <version>2.11.0</version>
      <version>2.11.1</version>
      <version>2.11.2</version>
      <version>2.12.0-alpha01</version>
      <version>2.12.0-beta01</version>
      <version>2.12.0-rc01</version>
      <version>2.12.0</version>
    </versions>
    <lastUpdated>20260923170431</lastUpdated>
  </versioning>
</metadata>
== androidx.room room-runtime ==
      <version>2.7.2</version>
      <version>2.8.0-alpha01</version>
      <version>2.8.0-beta01</version>
      <version>2.8.0-rc01</version>
      <version>2.8.0-rc02</version>
      <version>2.8.0</version>
      <version>2.8.1</version>
      <version>2.8.2</version>
      <version>2.8.3</version>
      <version>2.8.4</version>
      <version>2.8.5</version>
    </versions>
    <lastUpdated>20260909171146</lastUpdated>
  </versioning>
</metadata>
== androidx.datastore datastore-preferences ==
      <version>1.3.0-alpha04</version>
      <version>1.3.0-alpha05</version>
      <version>1.3.0-alpha06</version>
      <version>1.3.0-alpha07</version>
      <version>1.3.0-alpha08</version>
      <version>1.3.0-alpha09</version>
      <version>1.3.0-alpha10</version>
      <version>1.3.0-alpha11</version>
      <version>1.3.0-rc01</version>
      <version>1.3.0</version>
      <version>1.4.0-alpha01</version>
    </versions>
    <lastUpdated>20261216170214</lastUpdated>
  </versioning>
</metadata>
== KSP gradle plugin ==
      <version>2.2.20-RC-2.0.2</version>
      <version>2.2.20-RC2-2.0.2</version>
      <version>2.2.20-2.0.2</version>
      <version>2.2.20-2.0.3</version>
      <version>2.2.20-2.0.4</version>
      <version>2.2.21-RC-2.0.4</version>
      <version>2.2.21-RC2-2.0.4</version>
      <version>2.2.21-2.0.4</version>
      <version>2.2.21-2.0.5</version>
      <version>2.3.0</version>
      <version>2.3.1</version>
      <version>2.3.2</version>
      <version>2.3.3</version>
      <version>2.3.4</version>
      <version>2.3.5</version>
      <version>2.3.6</version>
      <version>2.3.7</version>
      <version>2.3.8</version>
      <version>2.3.9</version>
      <version>2.3.10</version>
      <version>2.3.11</version>
      <version>2.3.12</version>
      <version>2.3.13</version>
      <version>2.3.14</version>
      <version>2.3.15</version>
      <version>2.3.16</version>
    </versions>
    <lastUpdated>20261216203416</lastUpdated>
  </versioning>
</metadata>
```

## Benchmark results
```
== Checkpoint C: segmented vs single-stream (throttled) ==
payloadBytes=4194304 throttle=262144B/100ms
serialMs=1521 workers=1
parallelMs=359 workers=4 probeWindow=1048576
speedup=4.24x
```
