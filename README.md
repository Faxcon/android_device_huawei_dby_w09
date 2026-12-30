# Device tree for Huawei MatePad 11 (dby_w09)

Unofficial LineageOS 19.1 (Android 12.1) device tree for the Huawei MatePad 11 (2021), model `DBY-W09`.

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

## Status

The most tested version. It was in daily use on one tablet, with SELinux enforcing.

| Works | |
|:---|:---|
| Display 60/120 Hz, brightness, touch, tap to wake | yes |
| Audio, both cameras, Wi-Fi, Bluetooth, vibration | yes |
| Hotspot (Wi-Fi 6, 5 GHz) next to a Wi-Fi connection | yes |
| M-Pencil (2nd generation): pairing, battery, double tap | yes |
| Magnetic keyboard, closing its cover turns the screen off | yes |
| Histen, Huawei's tuning of the speakers (Settings > Sound, off by default) | yes, speakers only |
| LineageOS Recovery: OTA by `adb sideload`, SD card and Updater app | yes |
| "Update recovery" in the Updater app | yes |
| Miracast | partly, some sessions drop after a few seconds |
| GPS | yes; the first fix is slow, there is no assistance data |
| Night Light and Extra dim, in the display hardware | yes |
| HDMI output over USB-C | yes |
| Google apps (GApps), not included | yes, see [Google apps](#google-apps) |
| Google Cast | yes, needs Google Play services from a GApps package |
| DSU (Dynamic System Updates) | yes, tested with Google's Android 12L image; the camera does not work there |
| Off-mode charging | works with a wall charger and a computer; the kernel chooses the charger mode, because the `abl` of our tablet cannot (`CONFIG_INPUT_QPNP_POWER_ON_OFFLINE_CHARGING`). Charging speed not measured |

## Google apps

The ROM does not contain Google apps. If you want them, install a GApps package for Android 12.1 (arm64) from
recovery, after the ROM and before the first start.

**The package must be able to protect itself during ROM updates.** An update writes `system` anew. The ROM does not
know the files of Google apps and does not save them by itself. It only runs the scripts in `/system/addon.d` before
and after the update. The GApps package therefore has to put its own backup script there, for example
`/system/addon.d/30-gapps.sh`. With such a package, updates from LineageOS Recovery and TWRP kept the Google apps on
the tablet. Without the script they are gone after every update: install the package again before you start Android.

## Related repositories

| Path | Repository | Branch |
|:---|:---|:---|
| `device/huawei/dby_w09` | `Faxcon/android_device_huawei_dby_w09` | `lineage-19.1` |
| `kernel/huawei/dby_w09` | [`Faxcon/dby-w09-4.0`](https://github.com/Faxcon/dby-w09-4.0) | tag `archive/lineage-19.1-4.19.325` |
| `vendor/huawei/dby_w09` | [`faxcon/proprietary_vendor_huawei_dby_w09`](https://gitlab.com/faxcon/proprietary_vendor_huawei_dby_w09) on GitLab, or make it with `extract-from-ota.sh`, see [Proprietary files](#proprietary-files) | `lineage-19.1` |

Put this in `.repo/local_manifests/dby_w09.xml`:

```xml
<?xml version="1.0" encoding="UTF-8"?>
<manifest>
  <project name="Faxcon/android_device_huawei_dby_w09" path="device/huawei/dby_w09"
           remote="github" revision="lineage-19.1" />
  <project name="Faxcon/dby-w09-4.0" path="kernel/huawei/dby_w09"
           remote="github" revision="refs/tags/archive/lineage-19.1-4.19.325" clone-depth="1" />
</manifest>
```

## Proprietary files

`vendor/huawei/dby_w09` holds files from the `vendor`, `odm` and `system` partitions of Huawei's firmware. They belong to
Huawei and their suppliers and are not under the license of this repository. There are two ways to get them. Both give
the files of HarmonyOS 4.2.0.208 (C00E100) for `DBY-W09`, with the changes for LineageOS, and the stock files of
`prebuilt/`. You need only one of them.

| | A: GitLab | B: Huawei's OTA package |
|:---|:---|:---|
| What you do | Add lines to the local manifest, `repo sync` | Run one script |
| Download | About 0.4 GB | 4.8 GB, from Huawei's server |
| Extra tools | None | `curl`, `erofs-utils` (1.9 is tested) |
| Good for | Most people | Checking or changing where the files come from; the GitLab repository is gone |

### A: from GitLab

Add this to `.repo/local_manifests/dby_w09.xml` before `</manifest>`, then run `repo sync`:

```xml
  <remote name="dby-gitlab" fetch="https://gitlab.com/faxcon" />
  <project name="proprietary_vendor_huawei_dby_w09" path="vendor/huawei/dby_w09"
           remote="dby-gitlab" revision="lineage-19.1" clone-depth="1">
    <copyfile src="prebuilt/boot_ramdisk.gz" dest="device/huawei/dby_w09/prebuilt/boot_ramdisk.gz" />
    <copyfile src="prebuilt/boot_vbmeta.img" dest="device/huawei/dby_w09/prebuilt/boot_vbmeta.img" />
    <copyfile src="prebuilt/dtb.dtb" dest="device/huawei/dby_w09/prebuilt/dtb.dtb" />
    <copyfile src="prebuilt/libcamera_metadata_v30_ho4.so"
              dest="device/huawei/dby_w09/prebuilt/libcamera_metadata_v30_ho4.so" />
    <copyfile src="prebuilt/recovery_dtbo" dest="device/huawei/dby_w09/prebuilt/recovery_dtbo" />
  </project>
```

The `copyfile` lines put the stock files where the device tree expects them. If you clone without `repo`, copy
`vendor/huawei/dby_w09/prebuilt/*` to `device/huawei/dby_w09/prebuilt/` yourself.

### B: from Huawei's OTA package

The script gets the full OTA package `update_full_base.zip` from Huawei's server:

```bash
./device/huawei/dby_w09/extract-from-ota.sh --download
```

If you have the package already, or the server does not offer it any more:

```bash
./device/huawei/dby_w09/extract-from-ota.sh /path/to/update_full_base.zip
```

Other versions do not work, the script checks the SHA-256
`65c6039f24f9ba9c040e1ba9cf050e1720bf37f9ab293de7b16e7d004bc02213`. It needs 14 GB of free space, 19 GB with the
download. It takes about 8 minutes after the download and does not touch the tablet. It replaces
`vendor/huawei/dby_w09/proprietary` and makes the files of `prebuilt/`.

Leave the GitLab lines out of the local manifest if you use the script. Otherwise the next `repo sync` finds changed
files in `vendor/huawei/dby_w09`.

## Building

1. Get the proprietary files in one of the two ways of [Proprietary files](#proprietary-files).

2. Files in `prebuilt/`. They are not in this repository because they contain the kernel or parts of the
   stock firmware. Both ways of step 1 put these there:

   | File | Content |
   |:---|:---|
   | `dtb.dtb` | Stock DTB with a `ramoops@b0500000` node and the changes for DSU, see below |
   | `recovery_dtbo` | Stock `dtbo` image |
   | `boot_ramdisk.gz` | Ramdisk of the stock `boot` image, for `boot.img` below |
   | `boot_vbmeta.img` | Signature of the stock `boot` image, for DSU, see below |
   | `libcamera_metadata_v30_ho4.so` | Stock `system/lib64/libcamera_metadata.so`, needed by the camera HAL |

   `recovery/` is optional: images for "Update recovery", made by `scripts/pack_recovery.py`.

   The kernel is built from source with the clang of the LineageOS tree, and `releasetools.py` packs it with the
   stock ramdisk into the `boot.img` of the OTA. To ship a kernel that you have already tested, put both its
   `Image.gz` and the complete `boot.img` into `prebuilt/`. Then the kernel is not built,
   and the ROM has no kernel modules. Nothing we use needs them.

   The tested kernel is 4.19.325, tag `archive/lineage-19.1-4.19.325`. It was built with the same clang 12.0.7, but
   outside the ROM build, and shipped as a tested kernel. Only the older branch `lineage-19.1-4.19.157` was built as
   part of the ROM so far.

3. Build:

   ```bash
   source build/envsetup.sh
   breakfast dby_w09
   mka bacon
   ```

   Before an incremental full build, force a new version number. Otherwise Android does not notice the new
   ROM and keeps its package cache:

   ```bash
   touch device/huawei/dby_w09/device.mk
   rm -rf out/target/product/dby_w09/obj/PACKAGING/system_build_prop_intermediates
   find out/target/product/dby_w09 -name build.prop -not -path "*/obj/*" -delete
   ```

## Signing

`mka bacon` signs with the public test keys. Everybody has them, so do not share such a build and do not keep it
for daily use. Sign the finished build with your own keys:

1. Make the keys once, see [Signing Builds](https://wiki.lineageos.org/signing_builds). `releasekey`, `platform`,
   `shared`, `media` and `networkstack` are enough, the APEX modules of this build are flattened. Never put them
   into a repository, and do not lose them: updates have to come from the same keys.
2. The images for "Update recovery" have their own list of accepted keys, and `sign_target_files_apks` does not
   look into them. Before the build:

   ```bash
   ./device/huawei/dby_w09/scripts/pack_recovery.py <tested recovery kernel image> --ota-cert <keys>/releasekey.x509.pem
   ```

3. After the build, from the top of the tree. It needs `java`, for example from `prebuilts/jdk/jdk11/linux-x86/bin`:

   ```bash
   sign_target_files_apks -o -d <keys> \
       -e ServiceConnectivityResources.apk,ServiceWifiResources.apk,OsuLogin.apk=<keys>/releasekey \
       out/target/product/dby_w09/obj/PACKAGING/target_files_intermediates/*-target_files-*.zip signed-target_files.zip
   ota_from_target_files -k <keys>/releasekey --block --backup=true signed-target_files.zip signed-ota.zip
   ```

Going from test keys to private keys worked on the tablet without a wipe and without a migration build: Android
kept the data of all system apps. `CtsShimPrebuilt` and `CtsShimPrivPrebuilt` keep the signature of Google.

The builds of the maintainer are signed with this certificate (SHA-256 of `releasekey`). Builds with another
one come from somebody else:

```
98:79:A8:3E:BA:A4:92:22:9B:0D:3E:39:68:4C:C0:B9:FE:0A:51:D0:FE:0F:22:D2:C1:5D:A0:4C:6C:63:D6:8B
```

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
- **Stock files expect VNDK 30.** `extract-files.sh` runs `scripts/fixup_blobs.py`, which adapts them.

## License

Apache License 2.0, see [LICENSE](LICENSE), unless a file says otherwise. The stock firmware files that
`extract-files.sh` copies belong to Huawei, Qualcomm and other owners. They are not part of this repository and
not covered by its license.
