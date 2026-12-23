#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

# SELinux policy for the recovery ramdisk.
#
# Huawei's recovery_vendor ramdisk ends up on top of ours. It carries Huawei's
# own /sepolicy and /*_contexts, which replace ours. LineageOS Recovery cannot
# work with that policy when enforcing.
#
# init and libselinux look in /system/etc/selinux and /vendor/etc/selinux
# before the root directory, and Huawei's ramdisk has neither. Install a second
# copy there. The files in / stay, the build system expects them.

DBY_REC_ROOT := $(TARGET_RECOVERY_ROOT_OUT)
DBY_REC_PLAT_SELINUX := $(DBY_REC_ROOT)/system/etc/selinux
DBY_REC_SYSTEM_EXT_SELINUX := $(DBY_REC_ROOT)/system/system_ext/etc/selinux
DBY_REC_PRODUCT_SELINUX := $(DBY_REC_ROOT)/system/product/etc/selinux
DBY_REC_VENDOR_SELINUX := $(DBY_REC_ROOT)/vendor/etc/selinux

DBY_REC_SELINUX_FILES :=

# $(1): file in the recovery root, $(2): second copy
define dby-recovery-selinux-copy
DBY_REC_SELINUX_FILES += $(2)
$(2): $(DBY_REC_ROOT)/$(1)
	@mkdir -p $$(dir $$@)
	$$(hide) cp -f $$< $$@
endef

$(eval $(call dby-recovery-selinux-copy,sepolicy,$(DBY_REC_VENDOR_SELINUX)/precompiled_sepolicy))
$(foreach f,file property, \
    $(eval $(call dby-recovery-selinux-copy,plat_$(f)_contexts,$(DBY_REC_PLAT_SELINUX)/plat_$(f)_contexts)) \
    $(eval $(call dby-recovery-selinux-copy,system_ext_$(f)_contexts,$(DBY_REC_SYSTEM_EXT_SELINUX)/system_ext_$(f)_contexts)) \
    $(eval $(call dby-recovery-selinux-copy,product_$(f)_contexts,$(DBY_REC_PRODUCT_SELINUX)/product_$(f)_contexts)) \
    $(eval $(call dby-recovery-selinux-copy,vendor_$(f)_contexts,$(DBY_REC_VENDOR_SELINUX)/vendor_$(f)_contexts)))

# init only checks that this file exists before it looks for a precompiled
# policy instead of /sepolicy.
$(DBY_REC_PLAT_SELINUX)/plat_sepolicy.cil: $(DBY_REC_VENDOR_SELINUX)/precompiled_sepolicy
	@mkdir -p $(dir $@)
	$(hide) echo "; marker, see recovery_sepolicy.mk" > $@

DBY_REC_SELINUX_FILES += $(DBY_REC_PLAT_SELINUX)/plat_sepolicy.cil

# With that marker present init also needs the vendor policy version. Without
# it init aborts and the tablet reboots to the bootloader.
$(DBY_REC_VENDOR_SELINUX)/plat_sepolicy_vers.txt: $(DBY_REC_VENDOR_SELINUX)/precompiled_sepolicy
	@mkdir -p $(dir $@)
	$(hide) echo "$(BOARD_SEPOLICY_VERS)" > $@

DBY_REC_SELINUX_FILES += $(DBY_REC_VENDOR_SELINUX)/plat_sepolicy_vers.txt

ALL_DEFAULT_INSTALLED_MODULES += $(DBY_REC_SELINUX_FILES)
