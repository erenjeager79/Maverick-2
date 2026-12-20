# Verified STABLE Dependency Versions

Generated: 2026-12-19T18:26:02.014178Z by stable-probe workflow.
Selection: highest non-alpha/beta/rc version from official maven-metadata.

| Dependency | Latest stable | Recent versions (tail) |
|---|---|---|
| AGP (com.android.tools.build:gradle) | **9.5.3** | 9.6.0-alpha04, 9.6.0-alpha05, 9.6.0-alpha06, 9.6.0-alpha07, 9.6.0-alpha08, 9.6.0-alpha09, 9.6.0-rc01, 9.7.0-alpha01 |
| Kotlin (kotlin-gradle-plugin) | **2.5.0** | 2.4.20, 2.4.21-RC, 2.4.21, 2.5.0-Beta1, 2.5.0-Beta2, 2.5.0-RC, 2.5.0-RC2, 2.5.0 |
| Compose BOM | **2026.12.00** | 2026.05.00, 2026.05.01, 2026.06.00, 2026.06.01, 2026.08.00, 2026.09.00, 2026.11.01, 2026.12.00 |
| OkHttp | **5.5.1** | 5.2.2, 5.2.3, 5.3.0, 5.3.1, 5.3.2, 5.4.0, 5.5.0, 5.5.1 |
| MockWebServer | **5.5.1** | 5.2.2, 5.2.3, 5.3.0, 5.3.1, 5.3.2, 5.4.0, 5.5.0, 5.5.1 |
| kotlinx-coroutines-android | **1.11.0** | 1.9.0, 1.10.0, 1.10.1, 1.10.2, 1.11.0-rc01, 1.11.0-rc02, 1.11.0, 1.12.0-rc01 |
| kotlinx-coroutines-test | **1.11.0** | 1.9.0, 1.10.0, 1.10.1, 1.10.2, 1.11.0-rc01, 1.11.0-rc02, 1.11.0, 1.12.0-rc01 |
| room-runtime | **2.8.5** | 2.8.0-rc01, 2.8.0-rc02, 2.8.0, 2.8.1, 2.8.2, 2.8.3, 2.8.4, 2.8.5 |
| activity-compose | **1.13.1** | 1.12.4, 1.13.0-alpha01, 1.13.0-rc01, 1.13.0, 1.13.1, 1.14.0-alpha01, 1.14.0-alpha02, 1.14.0-alpha03 |
| core-ktx | **1.20.0** | 1.19.0-alpha01, 1.19.0-alpha02, 1.19.0-rc01, 1.19.0, 1.19.1, 1.20.0-alpha01, 1.20.0-rc01, 1.20.0 |
| datastore-preferences | **1.3.0** | 1.3.0-alpha07, 1.3.0-alpha08, 1.3.0-alpha09, 1.3.0-alpha10, 1.3.0-alpha11, 1.3.0-rc01, 1.3.0, 1.4.0-alpha01 |
| lifecycle-runtime-ktx | **2.11.1** | 2.12.0-alpha01, 2.12.0-alpha02, 2.12.0-alpha03, 2.12.0-alpha04, 2.12.0-alpha05, 2.12.0-alpha06, 2.12.0-alpha07, 2.12.0-rc01 |
| lifecycle-viewmodel-compose | **2.11.1** | 2.12.0-alpha01, 2.12.0-alpha02, 2.12.0-alpha03, 2.12.0-alpha04, 2.12.0-alpha05, 2.12.0-alpha06, 2.12.0-alpha07, 2.12.0-rc01 |
| junit | **4.13.2** | 4.13-beta-1, 4.13-beta-2, 4.13-beta-3, 4.13-rc-1, 4.13-rc-2, 4.13, 4.13.1, 4.13.2 |
| androidx.test.ext:junit | **1.3.0** | 1.3.0-alpha02, 1.3.0-alpha03, 1.3.0-beta01, 1.3.0-rc01, 1.3.0, 1.4.0-alpha01, 1.4.0-alpha03, 1.4.0-alpha04 |
| espresso-core | **3.7.0** | 3.7.0-alpha03, 3.7.0-alpha04, 3.7.0-beta01, 3.7.0-rc01, 3.7.0, 3.8.0-alpha01, 3.8.0-alpha03, 3.8.0-alpha04 |

## Probe confirmation (Checkpoint D, CI run 50547987566)

The workflow "Probe dependency metadata" step published official
maven-metadata for the D pins — all verified present and stable:

| Dependency | Pinned | Probe result |
|---|---|---|
| androidx.work:work-runtime | 2.10.1 | exists (stable line up to 2.11.x) |
| androidx.room:room-runtime | 2.8.5 | latest stable |
| androidx.datastore:datastore-preferences | 1.3.0 | latest stable (1.4.0-alpha only) |
| com.google.devtools.ksp | 2.3.16 | latest (KSP2) |

Re-probe before changing any pin.
