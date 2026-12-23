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

In daily use on one tablet, with SELinux enforcing.

| Works | |
|:---|:---|
| Display 60/120 Hz, brightness, touch, tap to wake | yes |
| Audio, both cameras, Wi-Fi, Bluetooth, vibration | yes |
| Hotspot (Wi-Fi 6, 5 GHz) next to a Wi-Fi connection | yes |
| M-Pencil (2nd generation): pairing, battery, double tap | yes |
| Magnetic keyboard | yes |
| LineageOS Recovery: OTA by `adb sideload`, SD card and Updater app | yes |
| "Update recovery" in the Updater app | yes |
| Miracast | partly, some sessions drop after a few seconds |
| GPS | finds satellites; no assistance data and no network location |
| Night Light | enabled in the source, not tested on the tablet yet |
| HDMI output, off-mode charging screen, DSU | not tested with the current build |

## Related repositories

| Path | Repository | Branch |
|:---|:---|:---|
| `device/huawei/dby_w09` | `Faxcon/android_device_huawei_dby_w09` | `lineage-19.1` |
| `kernel/huawei/dby_w09` | [`Faxcon/dby-w09-4.0`](https://github.com/Faxcon/dby-w09-4.0) | `lineage-19.1-4.19.157` |
| `vendor/huawei/dby_w09` | not published, make it with `extract-from-ota.sh` | |

Put this in `.repo/local_manifests/dby_w09.xml`:

```xml
<?xml version="1.0" encoding="UTF-8"?>
<manifest>
  <project name="Faxcon/android_device_huawei_dby_w09" path="device/huawei/dby_w09"
           remote="github" revision="lineage-19.1" />
  <project name="Faxcon/dby-w09-4.0" path="kernel/huawei/dby_w09"
           remote="github" revision="lineage-19.1-4.19.157" clone-depth="1" />
</manifest>
```

## Building

1. Proprietary files. They come from Huawei's full OTA package `update_full_base.zip` of HarmonyOS 4.2.0.208
   (C00E100) for `DBY-W09`. The script gets the package from Huawei's server (4.8 GB):

   ```bash
   ./device/huawei/dby_w09/extract-from-ota.sh --download
   ```

   If you have the package already, or the server does not offer it any more:

   ```bash
   ./device/huawei/dby_w09/extract-from-ota.sh /path/to/update_full_base.zip
   ```

   Other versions do not work, the script checks the SHA-256
   `65c6039f24f9ba9c040e1ba9cf050e1720bf37f9ab293de7b16e7d004bc02213`. It needs `curl`, `erofs-utils` (1.9 is
   tested) and 14 GB of free space, 19 GB with the download. It takes about 8 minutes after the download and
   does not touch the tablet. It replaces `vendor/huawei/dby_w09/proprietary`.

2. Files in `prebuilt/`. They are not in this repository because they contain the kernel or parts of the
   stock firmware. `extract-from-ota.sh` makes these:

   | File | Content |
   |:---|:---|
   | `dtb.dtb` | Stock DTB with a `ramoops@b0500000` node |
   | `recovery_dtbo` | Stock `dtbo` image |
   | `boot_ramdisk.gz` | Ramdisk of the stock `boot` image, for `boot.img` below |
   | `libcamera_metadata_v30_ho4.so` | Stock `system/lib64/libcamera_metadata.so`, needed by the camera HAL |

   `recovery/` is optional: images for "Update recovery", made by `scripts/pack_recovery.py`.

   The kernel is built from source with the clang of the LineageOS tree, and `releasetools.py` packs it with the
   stock ramdisk into the `boot.img` of the OTA. To ship a kernel that you have already tested, put both its
   `Image.gz` and the complete `boot.img` into `prebuilt/`. Then the kernel is not built.

   The kernel built this way (clang 12.0.7) has not been tried on the tablet yet. The one in daily use comes from the
   same source, built with clang 21.1.8.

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

Builds are signed with the public test keys. Use private keys before you share a build.

## What is special about this tablet

- **`super` also holds `hw_product` and `cust`.** The tablet does not boot without them and this tree does not
  build them. `releasetools.py` therefore only resizes `system`, `vendor` and `odm`. Do not use a stock full OTA
  generator, and there are no incremental OTAs.
- **Recovery is split.** `recovery` holds the kernel, `recovery_ramdisk` the user interface. The standard script
  for "Update recovery" knows one partition, so `rootdir/bin/dby_update_recovery.sh` replaces it.
- **Huawei's `recovery_vendor` ramdisk replaces files of ours**, among them the SELinux policy. See
  `recovery_sepolicy.mk`.
- **`VENDOR_SECURITY_PATCH` must stay at the stock value**, the keys of `/data` are bound to it.
- **Stock files expect VNDK 30.** `extract-files.sh` runs `scripts/fixup_blobs.py`, which adapts them.

## License

Apache License 2.0, see [LICENSE](LICENSE), unless a file says otherwise. The stock firmware files that
`extract-files.sh` copies belong to Huawei, Qualcomm and other owners. They are not part of this repository and
not covered by its license.
