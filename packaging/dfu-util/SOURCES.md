# Bundled USB DFU tools

MaraFlow ships these unmodified third-party programs so firmware can be flashed
without installing anything else. Each one is a separate program that MaraFlow
runs; none is linked into MaraFlow. Their licenses are in `licenses/` and are
installed next to the binaries.

| File | Upstream | License | SHA-256 |
|---|---|---|---|
| `windows/dfu-util.exe` | dfu-util 0.11, `dfu-util-0.11-binaries.tar.xz` → `win64/dfu-util-static.exe` (libusb linked in) | GPL-2.0-or-later (dfu-util), LGPL-2.1-or-later (libusb) | `662cc5c1c1992d0779c2f4201ae4770d60c6f56d8974ca71abdcf35927b9f87d` |
| `linux-x86_64/dfu-util` | same archive → `linux-amd64/dfu-util-static` (needs `libudev.so.1`) | GPL-2.0-or-later, LGPL-2.1-or-later | `4bb88a54938d6000b3aeb4c9edeefdcfed4e3746fdb2e26c07c6df231e2034b9` |
| `windows/qmk_driver_installer.exe` | qmk/qmk_driver_installer v1.01 (a libwdi fork) | GPL-3.0 | `ccd78a40e3db74a189f42e3eab93463ef6c214c4f928b586992d70863b094431` |
| `macos/dfu-util` | built here from `dfu-util-0.11.tar.gz`: universal (arm64 + x86_64), macOS 11+, libusb linked in statically (arm64: Homebrew libusb 1.0.29 `libusb-1.0.a`; x86_64: `darwin-x86_64/libusb-1.0.a` from the binaries archive); stripped | GPL-2.0-or-later, LGPL-2.1-or-later | `b8278bdedeae744837c131c5f9cbce6e3ad5779a01e8f91e0431e7972d591ebe` |

Sources:
- dfu-util: https://dfu-util.sourceforge.net/releases/ (`dfu-util-0.11.tar.gz`, SHA-256 `b4b53ba21a82ef7e3d4c47df2952adf5fa494f499b6b0b57c58c5d04ae8ff19e`; binaries archive SHA-256 `6450de30a7dcd8d8c1273f43f0b153f054fd24d85f7f38296b1ad8edbd2ddb25`)
- libusb: https://github.com/libusb/libusb
- qmk_driver_installer: https://github.com/qmk/qmk_driver_installer/releases/tag/v1.01

`windows/drivers.txt` is ours: it makes the driver installer bind WinUSB to the
STM32 ROM bootloader (USB 0483:DF11) only. The installer runs it with `--all`
(also for a device that is not plugged in) and never `--force`, so a driver the
user already has for that device (for example ST's) is kept.
