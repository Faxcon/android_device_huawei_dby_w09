# Vendor AIDs extracted from DBY-W09 HarmonyOS 4.2 vendor/etc/passwd & group
# Required for Qualcomm and Huawei vendor init scripts (host_init_verifier / fs_config).

[AID_VENDOR_QTI_DIAG]
value:2901

[AID_VENDOR_QDSS]
value:2902

[AID_VENDOR_RFS]
value:2903

[AID_VENDOR_RFS_SHARED]
value:2904

[AID_VENDOR_ADPL_ODL]
value:2905

[AID_VENDOR_QRTR]
value:2906

[AID_VENDOR_THERMAL]
value:2907

[AID_VENDOR_FASTRPC]
value:2908

[AID_VENDOR_QTR]
value:2909

[AID_VENDOR_HDB]
value:5501

[AID_VENDOR_DSM]
value:5502

[AID_VENDOR_HWHFD]
value:5503

[AID_VENDOR_SKYTONE]
value:5504

[AID_VENDOR_ACT_RCS]
value:5505

[AID_VENDOR_ODMF]
value:5506

[AID_VENDOR_INSTALLER]
value:5507

[AID_VENDOR_HBS]
value:5508

[AID_VENDOR_FACEID]
value:5510

[AID_VENDOR_DDMP]
value:5511

[AID_VENDOR_DMSDPDEVICE]
value:5512

[AID_VENDOR_CLOUDSERVICE]
value:5513

[AID_VENDOR_AIENGINE]
value:5514

[AID_VENDOR_DEVICEPROFILE]
value:5516

[AID_VENDOR_SECURITYSERVER]
value:5520

[AID_VENDOR_DEF]
value:5521

[AID_VENDOR_DMS]
value:5522

[AID_VENDOR_DSOFTBUS]
value:5525

[AID_VENDOR_USERIAM]
value:5526

[AID_VENDOR_AIRABILITY]
value:5528

[AID_VENDOR_HDCSYNCSERVICE]
value:5530

# File capabilities decoded from stock HO4 vendor/etc/fs_config_files

[vendor/bin/cnd]
mode: 0755
user: AID_SYSTEM
group: AID_SYSTEM
caps: NET_BIND_SERVICE NET_ADMIN BLOCK_SUSPEND

[vendor/bin/hw/android.hardware.bluetooth@1.0-service-qti]
mode: 0755
user: AID_BLUETOOTH
group: AID_BLUETOOTH
caps: NET_ADMIN BLOCK_SUSPEND

[vendor/bin/ims_rtp_daemon]
mode: 0755
user: AID_RADIO
group: AID_RADIO
caps: NET_BIND_SERVICE

[vendor/bin/imsdatadaemon]
mode: 0755
user: AID_RADIO
group: AID_RADIO
caps: NET_BIND_SERVICE

[vendor/bin/imsrcsd]
mode: 0755
user: AID_RADIO
group: AID_RADIO
caps: NET_BIND_SERVICE WAKE_ALARM BLOCK_SUSPEND

[vendor/bin/loc_launcher]
mode: 0755
user: AID_GPS
group: AID_GPS
caps: SETGID SETUID

[vendor/bin/pd-mapper]
mode: 0755
user: AID_SYSTEM
group: AID_SYSTEM
caps: NET_BIND_SERVICE

[vendor/bin/pm-service]
mode: 0755
user: AID_SYSTEM
group: AID_SYSTEM
caps: NET_BIND_SERVICE SYS_BOOT

[vendor/bin/sensors.qti]
mode: 0755
user: AID_SYSTEM
group: AID_SYSTEM
caps: NET_BIND_SERVICE

[vendor/bin/slim_daemon]
mode: 0755
user: AID_GPS
group: AID_GPS
caps: NET_BIND_SERVICE

[vendor/bin/xtwifi-client]
mode: 0755
user: AID_GPS
group: AID_GPS
caps: NET_BIND_SERVICE WAKE_ALARM BLOCK_SUSPEND
