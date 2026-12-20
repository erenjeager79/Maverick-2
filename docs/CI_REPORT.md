# CI Report — 7636b9d0

**Status:** `SUCCESS`

## Engine unit tests (JUnit XML)
```
tests=123 failures=0 errors=0 skipped=0
```

## APK
- `app/build/outputs/apk/debug/app-debug.apk` (15203985 bytes)
- SHA-256: `bf956229f6312e5ebd23ac503abfc6ab52b0b566b5e515c861ee64831f9de96f`

## lint.log — root error
```
w: file:///home/runner/work/Maverick-2/Maverick-2/app/src/main/java/com/fluxengine/app/FluxApp.kt:143:13 Unused return value of 'runCatching'. It was coerced to 'Unit' due to a functional parameter type.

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
Unable to strip the following libraries, packaging them as they are: libandroidx.graphics.path.so, libdatastore_shared_counter.so. Run with --info option to learn more.

> Task :app:packageDebug
> Task :app:createDebugApkListingFileRedirect
> Task :app:assembleDebug
gradle/actions: Writing build results to /home/runner/work/_temp/.gradle-actions/build-results/assemble-1797744816168.json

BUILD SUCCESSFUL in 46s
39 actionable tasks: 19 executed, 20 up-to-date
Consider enabling configuration cache to speed up this build: https://docs.gradle.org/9.9.4/userguide/configuration_cache_enabling.html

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
serialMs=1515 workers=1
parallelMs=326 workers=4 probeWindow=1048576
speedup=4.65x
```

## Buffer benchmark (§10)
```
# §10 buffer benchmark (median of 5 × 64 MiB)
# path: chunk copy + SHA-256 update (per buffer fill)
# runner: GitHub Actions (noisy — indicative)
size_kB	MiB_per_s
16	1756.5
32	1763.1
64	1760.2
128	1761.6
256	1759.4
512	1759.1
chosen=64kB (1760.2 MiB/s)
best=32kB (1763.1 MiB/s)
```
