//
// Copyright (C) 2026 Faxcon
//
// SPDX-License-Identifier: Apache-2.0
//

// Source of the code that fixup_blobs.py puts into the display service, 0x74a7c..0x74bcc:
//   clang --target=aarch64-linux-gnu -c composer_color_transform.S -o a.o
//   llvm-objcopy -O binary -j .text a.o a.bin

// HWCDisplayBuiltIn::RestoreColorTransform(), 0x74a7c..0x74b1c
.text
.org 0
restore:
    sub  sp, sp, #48
    stp  x29, x30, [sp, #16]
    str  x19, [sp, #32]
    add  x29, sp, #16
    mov  x19, x0
    ldr  x8, [x19, #392]          // color_mode_
    cbz  x8, 1f
    ldr  x0, [x19, #72]           // display_intf_
    cbz  x0, 1f
    bl   active
    cbz  w10, 1f                  // no color was asked for: do what the stock file does
    add  x2, x8, #48              // color_mode_->color_matrix_
    mov  w1, #16
    ldr  x9, [x0]
    ldr  x9, [x9, #248]           // DisplayInterface::SetColorTransform
    blr  x9
1:  ldr  x0, [x19, #32]           // callbacks_->Refresh(id_)
    ldr  x1, [x19, #56]
    bl   restore + (0x84d14 - 0x74a7c)
    ldr  x19, [sp, #32]
    ldp  x29, x30, [sp, #16]
    mov  w0, wzr
    add  sp, sp, #48
    ret
// w10 = the diagonal of color_mode_->color_matrix_ (x8 + 48) is not 1, 1, 1
active:
    ldr  d16, [x8, #48]
    ldr  d17, [x8, #88]
    ldr  d18, [x8, #128]
    fmov d19, #1.0
    fcmp d16, d19
    fccmp d17, d19, #0, eq
    fccmp d18, d19, #0, eq
    cset w10, ne
    ret
bad:
    mov  w0, #4                   // HWC2::Error::BadParameter
    ret
.org 0xa0, 0
// HWCDisplayBuiltIn::SetColorTransform(const float *matrix, android_color_transform_t), 0x74b1c..0x74bcc
set:
    cbz  x1, bad
    sub  sp, sp, #48
    stp  x29, x30, [sp, #16]
    str  x19, [sp, #32]
    add  x29, sp, #16
    mov  x19, x0
    ldr  x8, [x19, #392]
    cbz  x8, 2f
    bl   active
    mov  w11, w10
    ldp  q0, q1, [x1]
    ldp  q2, q3, [x1, #32]
    add  x2, x8, #48
    fcvtl  v4.2d, v0.2s
    fcvtl2 v5.2d, v0.4s
    fcvtl  v6.2d, v1.2s
    fcvtl2 v7.2d, v1.4s
    stp  q4, q5, [x2]
    stp  q6, q7, [x2, #32]
    fcvtl  v4.2d, v2.2s
    fcvtl2 v5.2d, v2.4s
    fcvtl  v6.2d, v3.2s
    fcvtl2 v7.2d, v3.4s
    stp  q4, q5, [x2, #64]
    stp  q6, q7, [x2, #96]
    bl   active
    orr  w10, w10, w11
    cbz  w10, 2f                  // was and stays without color
    ldr  x0, [x19, #72]
    mov  w1, #16
    ldr  x9, [x0]
    ldr  x9, [x9, #248]
    blr  x9
2:  ldr  x0, [x19, #32]
    ldr  x1, [x19, #56]
    bl   set + (0x84d14 - 0x74b1c)
    strb wzr, [x19, #388]
    strb wzr, [x19, #8]           // validated_
    ldr  x19, [sp, #32]
    ldp  x29, x30, [sp, #16]
    mov  w0, wzr
    add  sp, sp, #48
    ret
.org 0x150, 0
