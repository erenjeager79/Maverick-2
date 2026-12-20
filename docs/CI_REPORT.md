# CI Report — 5c552dc5

**Status:** `LINT_FAILURE`

## Engine unit tests (JUnit XML)
```
tests=139 failures=0 errors=0 skipped=0
```

## APK
- `app/build/outputs/apk/debug/app-debug.apk` (16050290 bytes)
- SHA-256: `b8677dbabec142ed564d8f7d3750be6ff889df38e246a92487fc9a27d74b13c0`

## lint.log — root error
```
/home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:67: Error: Upgrade Fragment version to at least 1.3.0. [InvalidFragmentVersionForActivityResult from androidx.activity]
/home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:67: Error: Upgrade Fragment version to at least 1.3.0. [InvalidFragmentVersionForActivityResult from androidx.activity]
  /home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:67: Error: Upgrade Fragment version to at least 1.3.0. [InvalidFragmentVersionForActivityResult from androidx.activity]
/home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/MainActivity.kt:67: Error: Upgrade Fragment version to at least 1.3.0. [InvalidFragmentVersionForActivityResult from androidx.activity]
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

> Task :app:stripDebugDebugSymbols
Unable to strip the following libraries, packaging them as they are: libandroidx.graphics.path.so, libdatastore_shared_counter.so. Run with --info option to learn more.

> Task :app:writeDebugSigningConfigVersions
> Task :app:packageDebug
> Task :app:createDebugApkListingFileRedirect
> Task :app:assembleDebug
gradle/actions: Writing build results to /home/runner/work/_temp/.gradle-actions/build-results/assemble-1797747740195.json

BUILD SUCCESSFUL in 50s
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
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SegmentedDownloader.kt:246:13 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SegmentedDownloader.kt:450:49 Unnecessary non-null assertion (!!) on a non-null receiver of type 'DownloadResult.Failed'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SegmentedDownloader.kt:664:13 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/SegmentedDownloader.kt:665:13 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/BufferBenchmarkTest.kt:70:9 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/HttpTransportContractTest.kt:49:9 Unused return value of 'runCatching'.
w: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/test/kotlin/com/fluxengine/engine/HttpTransportContractTest.kt:140:13 Unused return value of 'runCatching'.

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
== org.chromium.net cronet-embedded (checkpoint G, §03) ==
curl: (22) The requested URL returned error: 404
== com.google.android.gms play-services-cronet (checkpoint G, §03) ==
<?xml version='1.0' encoding='UTF-8'?>
<metadata>
  <groupId>com.google.android.gms</groupId>
  <artifactId>play-services-cronet</artifactId>
  <versioning>
    <latest>18.1.1</latest>
    <release>18.1.1</release>
    <versions>
      <version>16.0.0</version>
      <version>17.0.0</version>
      <version>17.0.1</version>
      <version>18.0.0</version>
      <version>18.0.1</version>
      <version>18.1.0</version>
      <version>18.1.1</version>
    </versions>
    <lastUpdated>20251009215748</lastUpdated>
  </versioning>
</metadata>
== org.chromium.net cronet-api (google maven) ==
      <version>73.3683.76</version>
      <version>74.3729.136</version>
      <version>75.3770.101</version>
      <version>76.3809.111</version>
      <version>92.4515.131</version>
      <version>94.4606.61</version>
      <version>95.4638.50</version>
      <version>98.4758.87</version>
      <version>98.4758.101</version>
      <version>101.4951.41</version>
      <version>102.5005.125</version>
      <version>105.5195.68</version>
      <version>106.5249.126</version>
      <version>108.5359.79</version>
      <version>113.5672.61</version>
      <version>119.6045.31</version>
      <version>141.7340.3</version>
      <version>143.7445.0</version>
      <version>500.0.1</version>
      <version>500.0.2</version>
      <version>500.1.0</version>
    </versions>
    <lastUpdated>20261001092658</lastUpdated>
  </versioning>
</metadata>
== org.chromium.net cronet-bundled (google maven) ==
<?xml version='1.0' encoding='UTF-8'?>
<metadata>
  <groupId>org.chromium.net</groupId>
  <artifactId>cronet-bundled</artifactId>
  <versioning>
    <latest>500.1.0</latest>
    <release>500.1.0</release>
    <versions>
      <version>500.0.1</version>
      <version>500.0.2</version>
      <version>500.1.0</version>
    </versions>
    <lastUpdated>20261001092658</lastUpdated>
  </versioning>
</metadata>
```

## Benchmark results
```
== Checkpoint C: segmented vs single-stream (throttled) ==
payloadBytes=4194304 throttle=262144B/100ms
serialMs=1516 workers=1
parallelMs=364 workers=4 probeWindow=1048576
speedup=4.16x
```

## Buffer benchmark (§10)
```
# §10 buffer benchmark (median of 5 × 64 MiB)
# path: chunk copy + SHA-256 update (per buffer fill)
# runner: GitHub Actions (noisy — indicative)
size_kB	MiB_per_s
16	1657.9
32	1645.4
64	1625.8
128	1638.4
256	1585.5
512	1643.0
chosen=64kB (1625.8 MiB/s)
best=16kB (1657.9 MiB/s)
```
