# CI Report — 239efd69

**Status:** `BUILD_FAILURE`

## Engine unit tests (JUnit XML)
```
(no test result XML found)
```

## APK
- (no APK produced)

## lint.log — root error
```
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/InMemoryDownloadStore.kt:59:26 Return type of 'suspend fun upsertSegment(segment: SegmentRecord): Any' is not a subtype of the return type of the overridden member 'suspend fun upsertSegment(segment: SegmentRecord): Unit' defined in 'com.fluxengine.engine.DownloadStore'.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/InMemoryDownloadStore.kt:70:26 Return type of 'suspend fun clearSegments(downloadId: Long): MutableList<SegmentRecord>?' is not a subtype of the return type of the overridden member 'suspend fun clearSegments(downloadId: Long): Unit' defined in 'com.fluxengine.engine.DownloadStore'.

```

## build.log — root error
```
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/InMemoryDownloadStore.kt:59:26 Return type of 'suspend fun upsertSegment(segment: SegmentRecord): Any' is not a subtype of the return type of the overridden member 'suspend fun upsertSegment(segment: SegmentRecord): Unit' defined in 'com.fluxengine.engine.DownloadStore'.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/InMemoryDownloadStore.kt:70:26 Return type of 'suspend fun clearSegments(downloadId: Long): MutableList<SegmentRecord>?' is not a subtype of the return type of the overridden member 'suspend fun clearSegments(downloadId: Long): Unit' defined in 'com.fluxengine.engine.DownloadStore'.

```

## test.log — root error
```
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/InMemoryDownloadStore.kt:59:26 Return type of 'suspend fun upsertSegment(segment: SegmentRecord): Any' is not a subtype of the return type of the overridden member 'suspend fun upsertSegment(segment: SegmentRecord): Unit' defined in 'com.fluxengine.engine.DownloadStore'.
e: file:///home/runner/work/Maverick-2/Maverick-2/engine/src/main/kotlin/com/fluxengine/engine/InMemoryDownloadStore.kt:70:26 Return type of 'suspend fun clearSegments(downloadId: Long): MutableList<SegmentRecord>?' is not a subtype of the return type of the overridden member 'suspend fun clearSegments(downloadId: Long): Unit' defined in 'com.fluxengine.engine.DownloadStore'.

```
