# Device tree for Huawei MatePad 11 (dby_w09)

Unofficial LineageOS 22.2 (Android 15) device tree for the Huawei MatePad 11 (2021), model `DBY-W09`.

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

**This branch is work in progress.** The branch for a normal installation is `lineage-19.1` in
[`Faxcon/android_device_huawei_dby_w09`](https://github.com/Faxcon/android_device_huawei_dby_w09).

## Status

State of 26 December 2026. It runs on one tablet, with SELinux **permissive**, a debug kernel and test keys.
Coming from 19.1, `/data` was formatted. An upgrade that keeps the data was not tried.

| | |
|:---|:---|
| Start, display with 120 Hz, brightness, rotation, touch | works |
| Wi-Fi, speakers | works |
| Sleep and deep Doze | works, about 0.25 % of the battery per hour with the screen off |
| Magnetic keyboard | works, also after a restart; not tried after Bluetooth was turned off and on |
| M-Pencil | connects as an input device; pairing, battery and double tap not checked on their own |
| Cameras | the app gets frames since the second build; pictures and video not checked closely |
| Histen | works on the speakers, only tried briefly |
| Bluetooth headphones, GPS, HDMI, Miracast, microSD, Widevine | not tested |
| Off-mode charging, fast charging | taken over from 19.1, not tested here |
| Google apps | not tested |

Known problems:

- **SELinux:** some denials are left (`unrmd`, `poweropt-service`, `thermal-engine`). They have to be solved before the
  kernel can be enforcing again.
- **Turned off on purpose:** Huawei's log service `hwhiview` and `vendor.atfwd`, a service for modem commands. Both
  crashed again and again, and the tablet has no mobile network.

## Google apps

The ROM does not contain Google apps. If you want them, you need a GApps package for Android 15 (arm64). Installing one was
not tested with this version. The package must bring its own backup script in `/system/addon.d`, otherwise every update
of the ROM removes the apps.

## Related repositories

| Path | Repository | Branch |
|:---|:---|:---|
| `device/huawei/dby_w09` | [`Faxcon/android_device_huawei_dby_w09`](https://github.com/Faxcon/android_device_huawei_dby_w09) | `lineage-22.2` |
| `kernel/huawei/dby_w09` | [`Faxcon/dby-w09-4.0`](https://github.com/Faxcon/dby-w09-4.0) | tag `archive/lineage-22.2-4.19.325` |
| `vendor/huawei/dby_w09` | [`Faxcon/proprietary_vendor_huawei_dby_w09`](https://gitlab.com/Faxcon/proprietary_vendor_huawei_dby_w09) on GitLab, or make it with `extract-from-ota.sh` | `lineage-22.2` |

Put this in `.repo/local_manifests/dby_w09.xml`. The kernel has to be added by hand, see the table.

```xml
<?xml version="1.0" encoding="UTF-8"?>
<manifest>
  <remote name="dby-gitlab" fetch="https://gitlab.com/Faxcon" />
  <project name="Faxcon/android_device_huawei_dby_w09" path="device/huawei/dby_w09"
           remote="github" revision="lineage-22.2" />
  <project name="proprietary_vendor_huawei_dby_w09" path="vendor/huawei/dby_w09"
           remote="dby-gitlab" revision="lineage-22.2" clone-depth="1">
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

2. Files in `prebuilt/`. They are not in this repository because they contain the kernel or parts of the
   stock firmware. Both ways of step 1 put these there:

   | File | Content |
   |:---|:---|
   | `dtb.dtb` | Stock DTB with a `ramoops@b0500000` node and the changes for DSU, see below |
   | `recovery_dtbo` | Stock `dtbo` image |
   | `boot_ramdisk.gz` | Ramdisk of the stock `boot` image, for `boot.img` below |
   | `boot_vbmeta.img` | Signature of the stock `boot` image, for DSU, see below |

   `recovery/` is optional: images for "Update recovery", made by `scripts/pack_recovery.py`.

   The kernel is built from source with the clang of the LineageOS tree, and `releasetools.py` packs it with the
   stock ramdisk into the `boot.img` of the OTA. To ship a kernel that you have already tested, put both its
   `Image.gz` and the complete `boot.img` into `prebuilt/`. Then the kernel is not built,
   and the ROM has no kernel modules. Nothing we use needs them.

   The kernel is 4.19.325, tag `archive/lineage-22.2-4.19.325`. So far it was built outside the ROM build with clang 12.0.7
   (r416183b) and put into `prebuilt/` this way.

3. Build:

   ```bash
   source build/envsetup.sh
   breakfast dby_w09
   mka otapackage
   ```

   The package is `out/target/product/dby_w09/lineage_dby_w09-ota.zip`. `bacon` works on more files that the package
   does not need.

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

## License

Apache License 2.0, see [LICENSE](LICENSE), unless a file says otherwise. The stock firmware files that
`extract-files.sh` copies belong to Huawei, Qualcomm and other owners. They are not part of this repository and
not covered by its license.
