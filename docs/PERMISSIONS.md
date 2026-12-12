# Permissions

All shown in **Agent → Capabilities** with a button to fix each one.

| Capability | Android mechanism | Needed for | Essential |
|---|---|---|---|
| Microphone | `RECORD_AUDIO` | Wake word, commands | Yes |
| Default assistant | `ROLE_ASSISTANT` | Overlay over other apps, screen reading on request | Yes |
| Instabox AI | Your gateway URL + token (encrypted) | Natural requests, plans | Yes |
| Screen control | Shizuku (started via wireless debugging) + HYDRA authorization | Tap/scroll/type inside apps, verifying launches | No |
| Screen text reading | In-app switch | Describing the screen when asked | No |
| Contacts | `READ_CONTACTS` | Messaging/calling by name | No |
| Flashlight | `CAMERA` | Torch | No |
| Screen lock | Device admin (lock policy only) | Locking by voice | No |
| Spoken replies | In-app switch | Voice output | No |

No root. HYDRA never enables Shizuku, accessibility or debugging by itself, and revoking any item takes effect immediately.
