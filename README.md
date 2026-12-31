# Device tree for Huawei MatePad 11 (dby_w09)

Unofficial LineageOS 24.0 (Android 17) device tree for the Huawei MatePad 11 (2021), model `DBY-W09`.

| Basic | Spec Sheet |
|---:|:---|
| CPU | Octa-core Kryo 585 |
| Chipset | Qualcomm Snapdragon 865 (SM8250, `kona`) |
| GPU | Adreno 650 |
| Shipped Android version | Android 10 based (API 29) |
| Stock firmware used here | HarmonyOS 4.2.0.208 (C00E100), vendor Android 11 |
| Display | 10.95", 2560 x 1600, IPS, 60/120 Hz |
| Wi-Fi / Bluetooth | Qualcomm QCA6390, Wi-Fi 6, Bluetooth 5.1 |
| Audio | 4x NXP TFA9874, WCD938x |

This is not an official LineageOS project. You need an unlocked bootloader.

**This experimental branch (`lineage-24.0-experimentation`) is work in progress.** It contains the features described
in [Experimental features](#experimental-features). The branch for a normal installation is `lineage-19.1` in
[`Faxcon/android_device_huawei_dby_w09`](https://github.com/Faxcon/android_device_huawei_dby_w09).

## Status

State of 30 December 2026. **It is the installed system of one tablet**, with SELinux permissive, a debug kernel and
test keys. LineageOS 24.0 was installed over LineageOS 22.2 on 27 December, the experimental features were then added
from recovery, one image at a time.

| | |
|:---|:---|
| Kernel 4.19.325 with the BPF code of 5.10 | starts LineageOS 22.2 and 24.0 |
| ROM | installed as the main system; the UI, Wi-Fi and USB work |
| External display | works at 60 Hz, a low saved resolution can give a black screen |
| Installation over LineageOS 22.2 | the `lineage-24.0` package works without formatting `/data`; a full OTA of this branch was not installed |
| SELinux | the test kernel is permissive, enforcing was not tested |

Before the first build, run `scripts/apply_patches.sh`. It keeps an external display at the refresh rate that the user
selected.

What still needs a closer look: `/data` (Huawei's F2FS on the new page cache of the kernel), memory management,
Wi-Fi, audio and sleep.

## Google apps

The ROM does not contain Google apps. If you want them, you need a GApps package for Android 17 (arm64). Installing one was
not tested with this version. The package must bring its own backup script in `/system/addon.d`, otherwise every update
of the ROM removes the apps.

## Related repositories

| Path | Repository | Branch |
|:---|:---|:---|
| `device/huawei/dby_w09` | [`Faxcon/android_device_huawei_dby_w09`](https://github.com/Faxcon/android_device_huawei_dby_w09) | `lineage-24.0-experimentation` |
| `kernel/huawei/dby_w09` | [`Faxcon/dby-w09-4.0`](https://github.com/Faxcon/dby-w09-4.0) | `lineage-24.0-4.19.325-experimentation` |
| `vendor/huawei/dby_w09` | [`Faxcon/proprietary_vendor_huawei_dby_w09`](https://gitlab.com/Faxcon/proprietary_vendor_huawei_dby_w09) on GitLab, or make it with `extract-from-ota.sh` | `lineage-24.0` |

Put this in `.repo/local_manifests/dby_w09.xml`. The kernel has to be added by hand, see the table.

```xml
<?xml version="1.0" encoding="UTF-8"?>
<manifest>
  <remote name="dby-gitlab" fetch="https://gitlab.com/Faxcon" />
  <project name="Faxcon/android_device_huawei_dby_w09" path="device/huawei/dby_w09"
           remote="github" revision="lineage-24.0-experimentation" />
  <project name="proprietary_vendor_huawei_dby_w09" path="vendor/huawei/dby_w09"
           remote="dby-gitlab" revision="lineage-24.0" clone-depth="1">
    <copyfile src="prebuilt/boot_ramdisk.gz" dest="device/huawei/dby_w09/prebuilt/boot_ramdisk.gz" />
    <copyfile src="prebuilt/boot_vbmeta.img" dest="device/huawei/dby_w09/prebuilt/boot_vbmeta.img" />
    <copyfile src="prebuilt/dtb.dtb" dest="device/huawei/dby_w09/prebuilt/dtb.dtb" />
    <copyfile src="prebuilt/recovery_dtbo" dest="device/huawei/dby_w09/prebuilt/recovery_dtbo" />
  </project>
</manifest>
```

## Building

1. Proprietary files, one of two ways:

   - **GitLab:** the vendor project of the local manifest above. It also puts the stock files of step 2 into `prebuilt/`.
     Nothing else to do.
   - **Huawei's OTA package:** leave the vendor project out of the manifest and run the script. It gets the package of
     HarmonyOS 4.2.0.208 (C00E100) from Huawei's server (4.8 GB) and makes the same files:

     ```bash
     ./device/huawei/dby_w09/extract-from-ota.sh --download
     ```

     With a package you already have, give its path instead of `--download`. Other versions do not work, the script
     checks the SHA-256. It needs `curl`, `erofs-utils` and 19 GB of free space.

   LineageOS 24.0 has no `prebuilts/vndk/v30`. Set `VNDK30_DIR` to that folder of an older source tree, for example of
   LineageOS 22.2, before you run the script.

2. Files in `prebuilt/`. They are not in this repository because they contain the kernel or parts of the
   stock firmware. Both ways of step 1 put these there:

   | File | Content |
   |:---|:---|
   | `dtb.dtb` | Stock DTB with a `ramoops@b0500000` node and the changes for DSU, see below |
   | `recovery_dtbo` | Stock `dtbo` image |
   | `boot_ramdisk.gz` | Ramdisk of the stock `boot` image, for `boot.img` below |
   | `boot_vbmeta.img` | Signature of the stock `boot` image, for DSU, see below |

   This branch also needs `dtbo.img`, see [Refresh rates](#refresh-rates).

   `recovery/` is optional: images for "Update recovery", made by `scripts/pack_recovery.py`.

   The kernel is built from source with the clang of the LineageOS tree, and `releasetools.py` packs it with the
   stock ramdisk into the `boot.img` of the OTA. To ship a kernel that you have already tested, put both its
   `Image.gz` and the complete `boot.img` into `prebuilt/`. Then the kernel is not built,
   and the ROM has no kernel modules. Nothing we use needs them.

   The kernel is 4.19.325, branch `lineage-24.0-4.19.325-experimentation` for this branch. So far it was built outside the ROM build with clang 12.0.7
   (r416183b) and put into `prebuilt/` this way.

3. Build:

   ```bash
   source build/envsetup.sh
   breakfast dby_w09
   mka otapackage
   ```

   The package is `out/target/product/dby_w09/lineage_dby_w09-ota.zip`. `bacon` works on more files that the package
   does not need. Analysing the build files takes about 33 GB of memory with `SOONG_INCREMENTAL_ANALYSIS=false`, and
   more than 40 GB without it.

   Before an incremental full build, force a new version number. Otherwise Android does not notice the new
   ROM and keeps its package cache:

   ```bash
   touch device/huawei/dby_w09/device.mk
   rm -rf out/target/product/dby_w09/obj/PACKAGING/system_build_prop_intermediates
   find out/target/product/dby_w09 -name build.prop -not -path "*/obj/*" -delete
   ```

## Signing

Builds of this branch are signed with the public test keys so far. Everybody has them, so do not share such a build and
do not use it for daily work. Signing with private keys was not tried yet. The steps of the `lineage-19.1` branch are not
enough: the APEX modules are no longer flattened and need keys of their own, see
[Signing Builds](https://wiki.lineageos.org/signing_builds).

## What is special about this tablet

- **`super` also holds `hw_product` and `cust`.** The tablet does not boot without them and this tree does not
  build them. `releasetools.py` therefore only resizes `system`, `vendor` and `odm`. Do not use a stock full OTA
  generator, and there are no incremental OTAs.
- **Recovery is split.** `recovery` holds the kernel, `recovery_ramdisk` the user interface. The standard script
  for "Update recovery" knows one partition, so `rootdir/bin/dby_update_recovery.sh` replaces it.
- **Huawei's `recovery_vendor` ramdisk replaces files of ours**, among them the SELinux policy. See
  `recovery_sepolicy.mk`.
- **`VENDOR_SECURITY_PATCH` must stay at the stock value**, the keys of `/data` are bound to it.
- **DSU needs the stock signature at the end of the `boot` partition.** The stock first stage `init` checks the
  system image of a DSU with AVB. The build takes care of it: `scripts/make_prebuilts.py` changes the device tree
  so that `init` finds the signature, and `releasetools.py` puts the signature into every `boot.img`, whatever the
  size of the kernel. Never do a factory reset inside a DSU, it may delete the keys of the real `/data`.
- **Stock files expect VNDK 30**, which Android no longer has. `extract-files.sh` runs `scripts/fixup_blobs.py`, which
  adapts them and adds the old libraries they need. `scripts/audit_vendor.py` finds libraries that are still missing.
  Run it before you install a build, the build itself does not notice.
- **Android 17 wants kernel 5.10.** Its BPF loader stops on older kernels. As on the official SM8250 devices of LineageOS,
  the 4.19 kernel carries the BPF code of 5.10, and `product.prop` sets `ro.bpf.kver_override`. The property alone does
  not help, the code has to be in the kernel.

## Display settings

Settings > Tablet extras, from `DbyParts`, holds the settings that this device adds: performance profile, screen
resolution, maximum brightness, Histen and the cover.

Screen resolution draws the built-in screen at 2560×1600, 1920×1200, 1280×800,
1920×1080 or 1280×720. The panel keeps its only mode, the default is 2560×1600. A change that is not confirmed in 15
seconds is undone. External displays use Android's own settings.

### Screen resolution — measured power consumption

Tested on the experimental build, unplugged, at a fixed 60 Hz and 50% manual brightness.
Each of the six conditions was measured for 120 seconds. The same local Sintel video
(1280×546, 24 fps, AVC) was played in VLC. Display density was scaled proportionally to
keep the UI at approximately the same physical size.

| Android rendering resolution | DPI | Idle current | Idle power | Idle saving | Video current | Video power | Video saving |
|---|---:|---:|---:|---:|---:|---:|---:|
| 2560×1600 (native) | 312 | 262.8 mA | 1053.1 mW | — | 312.9 mA | 1250.4 mW | — |
| 1920×1200 | 234 | 259.0 mA | 1037.3 mW | 1.5% | 322.5 mA | 1287.4 mW | −3.0% |
| 1280×800 | 156 | 260.6 mA | 1043.3 mW | 0.9% | 322.7 mA | 1287.5 mW | −3.0% |

Savings are relative to native rendering resolution; negative values indicate higher observed
power. These are total tablet measurements, not panel-only power. The physical LCD remains
at 2560×1600 regardless of Android rendering resolution.

**No reliable power saving was demonstrated for idle or video playback.** Despite rendering
44% or 75% fewer pixels, idle power changed by only about 1%. Video power was about 3% higher
in this run, but the charge counter indicated only a 0.7–0.9% increase in average current.
These single-run measurements used slightly different video starting positions, so the small
differences do not establish that lowering resolution increases power consumption.

For these workloads, native resolution preserves image quality, while brightness and refresh
rate have a much larger measured impact on power. GPU-intensive games and 3D rendering were
not tested; lower rendering resolutions may still improve performance or reduce GPU load.

## Experimental features

These features are specific to the experimental branch. They are not part of the normal LineageOS 24.0 device branch.

### Performance profiles

Settings > Tablet extras > Performance profile. The profiles are our own, they do not use Huawei's services and need no
change to the common Android source. The choice survives a restart.

| Profile | Middle cores (CPU4-6) | Fastest core (CPU7) | Other changes |
|:---|---:|---:|:---|
| Power saving | up to 1766 MHz | up to 2074 MHz | the two options below |
| Balanced (default) | up to 2419 MHz | up to 2842 MHz | none |
| Performance | up to 2419 MHz | up to 2842 MHz | the scheduler prefers the fast cores for the app in front (`sched_boost`, `schedtune.boost`) |

The limits are steps of the stock frequency table. Nothing is overclocked and the thermal protection is unchanged.

Options of the power saving profile:

- **Highest refresh rate:** 60, 72, 90, 96 or 120 Hz, the default is 120 Hz. Android's Battery Saver normally limits the
  screen to 60 Hz. With this profile the selected rate is used instead, also while Battery Saver is on.
- **Also turn on Battery Saver:** off by default. Android itself turns Battery Saver off while charging.

`rootdir/etc/dby_performance.rc` sets the processor values, `DbyParts` holds the settings, and `RefreshRateCapPlugin`
in `brightness_plugin` sets the refresh rate limit.

Tested on one tablet by adding the files to an installed build: the processor limits, the refresh rate limits and a
restart. A full OTA with this feature was not built yet. The Quick Settings tile was not tested.

#### Measured performance and power

Geekbench 7.1.0 CPU, 31 December 2026, running from the battery at 50% brightness. The tablet cooled down for 2 minutes
before each run. Power is that of the whole tablet, including the screen.

| | Performance | Balanced | Power saving | Power saving + Battery Saver* |
|:---|---:|---:|---:|---:|
| Single-core score | 1087 | 1068 | 811 | 808 |
| Multi-core score | 3382 | 3408 | 2886 | 2854 |
| Duration of the test | 380 s | 382 s | 454 s | 458 s |
| Average power during the test | 2.77 W | 2.68 W | 2.13 W | 2.02 W |
| Highest power | 7.6 W | 7.7 W | 5.3 W | 5.1 W |
| Energy for one test | 292 mWh | 284 mWh | 268 mWh | 257 mWh |
| Idle power before the test | 0.95 W | 0.91 W | 0.93 W | 0.92 W |
| CPU temperature, average / highest | 47 / 83 °C | 47 / 83 °C | 40 / 59 °C | 40 / 58 °C |
| Battery temperature, start / highest | 23.5 / 27.6 °C | 24.6 / 28.5 °C | 25.4 / 27.5 °C | 25.5 / 27.6 °C |

\* This run was limited to 60 Hz, the others to 120 Hz. The test script did not set the refresh rate option of the
profile, so a part of the difference to "Power saving" may come from the screen.

- Power saving used about 21% less power than Balanced, for a 24% lower single-core and a 15% lower multi-core score.
  The same work takes longer, so the energy for one test was only about 6% lower.
- Performance and Balanced have the same highest frequencies. Their results are too close to tell apart.
- Each condition was measured once. Do not rely on differences of a few percent. Long loads were not tested.

Performance makes a difference when scrolling. Janky frames in Aurora Store at 120 Hz, 13 rounds with the profiles
taking turns, measured while charging:

| | Performance | Balanced | Power saving |
|:---|---:|---:|---:|
| Janky frames | 0.5% | 9.1% | 10.2% |
| Frame time, median / 99th percentile | 9.2 / 15.8 ms | 14.6 / 34.0 ms | 14.0 / 37.5 ms |

### Refresh rates

Huawei only uses 60 and 120 Hz. This branch adds 12, 24, 30, 48, 72, 90 and 96 Hz with a changed `dtbo`:

```bash
device/huawei/dby_w09/scripts/make_dtbo.py device/huawei/dby_w09/prebuilt/recovery_dtbo device/huawei/dby_w09/prebuilt/dtbo.img
```

`releasetools.py` then puts it into the OTA. It needs the kernel of the branch `lineage-24.0-4.19.325-experimentation`,
the build stops with another one. It also stops without `dtbo.img`.

- **12 Hz is optional and off by default** because of flicker: at 12 Hz a slight flicker is visible on the tested tablet,
  at 24 Hz it is not noticeable. The panel is not specified for 12 Hz, each frame stays for 83 ms. `DbyParts` sets the
  minimum refresh rate to 24 Hz at the first start, if it was never set. Settings has no menu for it.

  Turn 12 Hz on:

  ```bash
  adb shell settings put system min_refresh_rate 0
  ```

  Turn it off again:

  ```bash
  adb shell settings put system min_refresh_rate 24
  ```

  In a root shell on the tablet use the same commands without `adb shell`. Touch at 12 Hz got only short tests.
- Android chooses the rate: 24 Hz when nothing moves, the rate of a video if the app tells it, 120 Hz on touch. Videos
  with 23.976 frames per second get 72 Hz, because Android does not go below 60 Hz for them.
- **`boot` and `dtbo` belong together.** After a change back to a ROM with an older kernel write the stock `dtbo` too. The
  old kernel does not know the new rates: the picture moves or touch stops.
- Short touch tests measured about 120 reports/s at 60 and 120 Hz, 72 at 48 and 72 Hz, 90 at 90 Hz, and 95 at 96 Hz.
  **Known issue at 48 Hz:** longer video testing recorded repeated touchscreen frame-read errors and timeouts.
  The panel refresh rate itself was correct, but touchscreen stability at 48 Hz is not established.
- An OTA with `dtbo` was not installed yet. The images were written from recovery, one by one.

#### Measured power consumption

Measured unplugged at a fixed brightness. These are total tablet power readings, not panel-only measurements.
Each forced refresh rate was tested for 120 seconds (60 seconds for the 30 fps/120 Hz reference).

| Scenario | Lower refresh rate | Power | At 120 Hz | Power saving |
|---|---:|---:|---:|---:|
| Idle, 50% brightness | 24 Hz | 859.2 mW | 1274.5 mW | 32.6% |
| Idle, 100% brightness | 24 Hz | 4133.3 mW | 4552.3 mW | 9.2% |
| Scrolling, 50% brightness | 60 Hz | 1620.8 mW | 1969.4 mW | 17.7% |
| Scrolling, 50% brightness | 90 Hz | 1827.3 mW | 1969.4 mW | 7.2% |
| 24 fps video, 50% brightness | 24 Hz | 1178.1 mW | 1537.8 mW | 23.4% |
| 30 fps video, 50% brightness | 30 Hz | 1198.3 mW | 1545.7 mW | 22.5% |
| 60 fps video, 50% brightness | 60 Hz | 1348.5 mW | 1599.2 mW | 15.7% |

All three videos selected their matching refresh rates automatically. The videos differ in resolution, content and
player; compare rates within a scenario, not absolute consumption between videos. These are single-run measurements,
not guaranteed battery-life improvements. Small differences require repeated tests.

#### Estimated power at low brightness (not measured)

Using the measured 60 Hz idle brightness curve, apply its power difference from 50% brightness to each workload's
measured 50% baseline. This assumes the backlight-related power difference is independent of workload and refresh
rate. It is an approximation, not an additional device test.

Estimated total power at **10% brightness**, in watts:

| Scenario | 24 Hz | 30 Hz | 48 Hz | 60 Hz | 72 Hz | 90 Hz | 96 Hz | 120 Hz |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Idle | 0.649 | 0.700 | — | 0.802 | — | — | — | 1.065 |
| Scrolling | — | — | — | 1.411 | — | 1.617 | — | 1.759 |
| 24 fps video | 0.968 | — | 1.098* | — | 1.226 | — | 1.240 | 1.328 |
| 30 fps video | — | 0.988 | — | 1.099 | — | 1.251 | — | 1.336 |
| 60 fps video | — | — | — | 1.139 | — | — | — | 1.389 |

Estimated savings versus 120 Hz at the **same brightness** (50% column measured):

| Scenario / rate | Minimum | 10% | 20% | 30% | 40% | 50% measured |
|---|---:|---:|---:|---:|---:|---:|
| Idle / 24 Hz | 39.4% | 39.0% | 39.1% | 35.9% | 34.6% | 32.6% |
| 24 fps / 24 Hz | 27.3% | 27.1% | 27.1% | 25.3% | 24.6% | 23.4% |
| 30 fps / 30 Hz | 26.2% | 26.0% | 26.0% | 24.3% | 23.6% | 22.5% |
| 60 fps / 60 Hz | 18.2% | 18.0% | 18.1% | 16.9% | 16.5% | 15.7% |
| Scrolling / 60 Hz | 19.9% | 19.8% | 19.8% | 18.8% | 18.4% | 17.7% |
| Scrolling / 90 Hz | 8.1% | 8.1% | 8.1% | 7.7% | 7.5% | 7.2% |

The independent low-brightness idle pilot measured about 34.3% power saving at 24 vs 120 Hz, compared with 39.0%
estimated at 10%. The pilot did not record an exact slider percentage. Low-brightness video and scrolling estimates
are not directly verified. Small differences between 0–20% are within the observed noise. * 48 Hz has a known
touchscreen stability issue.

**[Interactive display power calculator](docs/display-power-calculator.html)** — download the HTML file and open it
in your browser for the brightness slider, selectable workloads, refresh-rate comparison and all-workload table.
It runs offline without dependencies. GitHub's README/HTML file view does not execute the calculator's JavaScript.

### Maximum brightness

Settings > Display > Maximum brightness has a separate on/off switch, like Dark theme. Tap the row to open its
settings, even when the switch is off.

- The slider sets a limit from 50% to 95% of the original Android brightness slider range, in 1% steps.
- The feature is off by default (70% saved limit). When off, the slider is disabled and the display is unrestricted
  by this feature. The selected limit is remembered.
- The limit applies to the built-in screen, without requiring an additional adjustment of the main brightness slider.
  External displays are not affected. Android's other brightness limits, including thermal limits, are retained.
- The settings screen includes a power savings table based on measurements on this tablet.

The following results are from an idle home screen at 60 Hz, unplugged, at each brightness for approximately
45 seconds. Savings are relative to the measured total tablet power at full brightness (4275.6 mW), not the power of
the panel alone or a guaranteed battery-life improvement.

| Brightness limit | Total power | Savings vs. 100% |
|---:|---:|---:|
| 50% | 995.6 mW | 76.7% |
| 60% | 1172.2 mW | 72.6% |
| 70% | 1349.2 mW | 68.4% |
| 80% | 1846.1 mW | 56.8% |
| 90% | 2611.2 mW | 38.9% |
| 95% | Not measured | Not measured |

The device tree builds `DbyBrightnessSettings` and `DbyBrightnessPlugin`. It enables the OEM display plugin flag
through its device-specific release configuration and loads the provider through a resource overlay. The provider
uses Android's existing `DisplayManagerInternal.setBrightnessCap` API to clamp actual display brightness. No
changes to the common Android framework source are needed for this feature.

The settings UI and immediate brightness adjustment were tested on the tablet after installing the required
system components through recovery. Full experimental OTA installation, HDR and thermal interactions have not
been specifically verified. This is an experimental implementation, not a claim of official LineageOS approval.

## License

Apache License 2.0, see [LICENSE](LICENSE), unless a file says otherwise. The stock firmware files that
`extract-files.sh` copies belong to Huawei, Qualcomm and other owners. They are not part of this repository and
not covered by its license.
