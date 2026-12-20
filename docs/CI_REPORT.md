# CI Report — 40982916

**Status:** `BUILD_FAILURE`

## Engine unit tests (JUnit XML)
```
tests=116 failures=2 errors=0 skipped=0
failed:
  - com.fluxengine.engine.AdaptiveControllerTest#conservative initial count clamped to bounds
  - com.fluxengine.engine.SegmentedDownloaderAdaptiveTest#server backpressure reduces the worker target
```

## APK
- (no APK produced)

## lint.log — root error
```
e: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:29:34 Unresolved reference 'icons'.
e: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:30:34 Unresolved reference 'icons'.
e: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:161:43 Unresolved reference 'Icons'.

```

## build.log — root error
```
e: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:29:34 Unresolved reference 'icons'.
e: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:30:34 Unresolved reference 'icons'.
e: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:161:43 Unresolved reference 'Icons'.

```

## test.log — root error
```
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/HttpTransport.kt:40:9 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/HttpTransport.kt:41:9 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/InMemoryDownloadStore.kt:54:27 The corresponding parameter in the supertype 'DownloadStore' is named 'segments'. This may cause problems when calling this function with named arguments.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/InMemoryDownloadStore.kt:73:9 Expression is unused.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/OkHttpTransport.kt:139:17 Unused return value of 'runCatching'. It was coerced to 'Unit' due to a functional parameter type.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SegmentedDownloader.kt:222:13 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SegmentedDownloader.kt:425:49 Unnecessary non-null assertion (!!) on a non-null receiver of type 'DownloadResult.Failed'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SegmentedDownloader.kt:639:13 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SegmentedDownloader.kt:640:13 Unused return value of 'runCatching'.

```

## Test failure details
```
AdaptiveControllerTest > conservative initial count clamped to bounds FAILED
    java.lang.IllegalArgumentException: initialWorkers out of range
        at com.fluxengine.engine.AdaptiveController.<init>(AdaptiveController.kt:47)
        at com.fluxengine.engine.AdaptiveController.<init>(AdaptiveController.kt:22)
        at com.fluxengine.engine.AdaptiveControllerTest.conservative initial count clamped to bounds(AdaptiveControllerTest.kt:32)
---
SegmentedDownloaderAdaptiveTest > server backpressure reduces the worker target FAILED
    java.lang.AssertionError: got Failed(httpCode=null, message=Incomplete coverage: 1048576 of 2097152 bytes)
        at org.junit.Assert.fail(Assert.java:89)
        at org.junit.Assert.assertTrue(Assert.java:42)
        at com.fluxengine.engine.SegmentedDownloaderAdaptiveTest$server backpressure reduces the worker target$1.invokeSuspend(SegmentedDownloaderAdaptiveTest.kt:89)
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
serialMs=1522 workers=1
parallelMs=357 workers=4 probeWindow=1048576
speedup=4.26x
```
