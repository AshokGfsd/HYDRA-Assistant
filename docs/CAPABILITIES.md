# Capabilities (v0.29)

Legend: ✅ implemented and unit/CI tested · 📱 needs physical-device verification · ⛔ not supported

| Area | Capability | Status | Notes |
|---|---|---|---|
| Navigation | Open app by name | ✅📱 | Verified in front when Shizuku is authorized; otherwise dispatched. |
| Navigation | Back, home | ✅📱 | Shizuku. Verified by screen/foreground change. |
| Screen | Tap element by label | ✅📱 | Text, description, resource ID; confidence scoring; asks when two match. |
| Screen | Scroll (until an item appears) | ✅📱 | Up to 8 swipes; stops at list end. |
| Screen | Type into a field | ✅📱 | Up to 100 ASCII characters. Search fields are submitted, others never. Tamil text not yet (Android `input text` limit). |
| Screen | Long press, drag | ⛔ | Not yet registered. |
| Screen | Describe the screen | ✅ | Existing screen reader (on request) and Vision capture with consent. |
| Media | YouTube search | ✅ | Intent; verified in front with Shizuku. |
| Media | Play best matching result | ✅📱 | Ads skipped; asks when partial matches tie; checks for player controls. |
| Media | Pause/resume/next/previous | ✅ | Android media session. |
| Calculator | Key sequences up to 12 keys | ✅📱 | v0.28; display checked after every tap. |
| Device | Volume, flashlight, lock, battery, time | ✅ | Volume/torch/lock verified by Android state. |
| Device | Mobile data, hotspot | ⛔ | Android only allows the user to toggle these; HYDRA opens the screen. |
| Communication | SMS/WhatsApp draft, dialer | ✅ | Contact resolved on phone. You press Send/Call. |
| Communication | Sending messages, placing calls automatically | ⛔ | By design. |
| Payments, purchases, installs, deletion, sign-in | | ⛔ | Refused by `ScreenPolicy`. |
