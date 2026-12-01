# Cross-platform development packages

These packages contain the same offline-first Retail POS application. Desktop installers bundle a Java runtime. Existing shop records are not included in the packages.

| Platform | Package | Architecture |
|---|---|---|
| Android | Installable development APK | Supported Android devices, Android 11/API 30 or newer |
| Windows | MSI and EXE | x64 |
| Linux | DEB, RPM; local portable tar.gz | x64 |
| macOS | DMG | Separate Intel x64 and Apple Silicon arm64 builds |

These are development packages. The Android APK built locally uses the existing local debug signing key. Desktop packages have no production code-signing identity, and Mac builds are not notarized. Building an installer does not establish physical installation, upgrade, printer or merchant acceptance.

## Current build

The native package matrix is [run 46632806631](https://github.com/iredox10/nigerian-retail-pos/actions/runs/46632806631), source `4b936146b67f3f5c1b10beeb2612d7c1d1ba1067`. Each build runs shared domain/protocol/recovery checks and the desktop cloud-file permission tests before packaging. Mac jobs additionally check the launcher's actual Mach-O architecture. Package manifests record source commit, byte length and SHA-256 for each real output; absent/empty outputs fail collection.

All four native desktop jobs passed, including the architecture checks for both Mac launchers. Download links (GitHub login may be required; artifacts are retained for 14 days):

| Build | Download |
|---|---|
| Windows x64 MSI + EXE | [Windows installers](https://github.com/iredox10/nigerian-retail-pos/actions/runs/46632806631/artifacts/15478874476) |
| Linux x64 DEB + RPM | [Linux installers](https://github.com/iredox10/nigerian-retail-pos/actions/runs/46632806631/artifacts/15480626310) |
| macOS Intel DMG | [Intel Mac](https://github.com/iredox10/nigerian-retail-pos/actions/runs/46632806631/artifacts/15481117688) |
| macOS Apple Silicon DMG | [Apple Silicon Mac](https://github.com/iredox10/nigerian-retail-pos/actions/runs/46632806631/artifacts/15479992091) |

Each downloaded ZIP includes its manifest with actual package hashes. Reviewed manifests and run metadata are retained under `artifacts/cross-platform/build-46632806631/`. Windows/macOS installers and the DEB were built on CI and are available through these downloads; the local Android/RPM/portable files are listed below.

Local files are under `dist/cross-platform/` (ignored by Git):

- `android/androidApp-debug.apk`
- `linux-x64/retailpos-0.1.0-1.x86_64.rpm`
- `linux-x64/RetailPOS-0.1.0-linux-x64.tar.gz`

The local RPM was inspected with `rpm -qp`. The portable archive contains its launcher and runtime and was checked not to include a shop database. These packages have not been installed over merchant records as part of this build.

## Rebuild

Use JDK 17 and the committed Gradle wrapper. Native installer generation runs on its matching operating system; changing an extension is not cross-compilation.

```sh
# Android, with Android SDK platform 35/build tools configured
./gradlew :androidApp:assembleDebug

# Linux; install dpkg/fakeroot and rpm build tooling as required
./gradlew :desktopApp:packageDeb :desktopApp:packageRpm

# macOS; run separately on Intel and Apple Silicon
./gradlew :desktopApp:packageDmg
```

```powershell
# Windows, with WiX available to jpackage
./gradlew.bat :desktopApp:packageMsi :desktopApp:packageExe
```

The `Cross-platform desktop packages` workflow also supports manual dispatch. It uses Ubuntu 24.04, Windows Server 2022, macOS 15 Intel and macOS 15 arm64 runners. The collector is `scripts/collect_packages.py`.

Windows/Linux currently use package version `0.1.0`. macOS uses native package version `1.0.0` because Apple's package-version rules require a non-zero major version. This is the same development application source, not a separate feature release. Production signing, version/release policy, physical upgrades and distribution-store submission remain separate work.
