---
name: connect-phone
description: Connect an Android phone to this computer using 简连, check phone connection status or stop phone access. Use only for explicit phone pairing, management, or disconnection requests such as 连接手机、简连、远程续聊、手机连接状态、停止手机连接。
---

Respond in the language used by the user.

For a request to connect a phone or manage devices, call the plugin’s connect_phone tool once. The local ChatGPT pairing panel opens on this computer. Ask the user to select the window and choose 开启连接, then scan the code in the Android 简连 app. Only the user can enable sharing or add a device from the local panel. For unbinding, direct them to select the phone and click 解除绑定 there.

For status, call phone_status. For an explicit request to stop phone access, call pause_phone. Report only the confirmed status. Do not ask for pairing digits or private keys, paste them into chat, or capture the QR code.

If the local tool is unavailable, explain that this plugin needs a local desktop thread. The user can also open the packaged native panel from the local installation folder. Do not modify any system or network settings.
