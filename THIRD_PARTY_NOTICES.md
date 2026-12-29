# Third-party notices

This repository contains or depends on the following third-party components.

## QR Code generator library (Java)

- Files: `tvkit/app/java/io/nayuki/qrcodegen/{QrCode,QrSegment,BitBuffer,DataTooLongException}.java`
- Copyright (c) Project Nayuki
- License: MIT
- Source: https://www.nayuki.io/page/qr-code-generator-library
- The original MIT license notice is retained in the header of each file.
- Used by `QrBitmap.java` to render the LAN share URL as a QR code.

License text:

Permission is hereby granted, free of charge, to any person obtaining a copy of
this software and associated documentation files (the "Software"), to deal in
the Software without restriction, including without limitation the rights to
use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of
the Software, and to permit persons to whom the Software is furnished to do so,
subject to the following conditions:

- The above copyright notice and this permission notice shall be included in
  all copies or substantial portions of the Software.
- The Software is provided "as is", without warranty of any kind, express or
  implied, including but not limited to the warranties of merchantability,
  fitness for a particular purpose and noninfringement. In no event shall the
  author or copyright holder be liable for any claim, damages or other
  liability arising from, out of or in connection with the Software or the use
  or other dealings in the Software.

## Android SDK / NDK / JDK

Not redistributed here. Build-time only; subject to their own licenses
(Android SDK License, Android NDK License, Oracle/OpenJDK licenses).

## Android / GSI / Amlogic / Google components

Firmware base images, GMS/Google apps, and Amlogic flashing/packing tools are
not redistributed in this repository. Users must obtain them separately and
comply with their respective licenses. TVKit source code is independent of
these components.

## Thorium WebView (system image binary, not in this source tree)

- Package: `com.thorium.webview`
- File used in the firmware image: `SystemWebView_arm32.apk` (Thorium WebView 159.0.8154.74, armeabi-v7a, sha256 `b25e3e9850c37fc8e33fa37f312f9e72c33d030a8412950b2d5dc289732ba200`)
- Source / downloads: https://github.com/gz83/thorium/releases
- License: BSD-3-Clause (repository metadata; Chromium and its third-party components retain their own licenses)
- The APK is **not** included in this source repository; it is referenced only for firmware image integration.
- The `tools/webview/` overlay registers the package name and signing certificate; it contains no Thorium code.
