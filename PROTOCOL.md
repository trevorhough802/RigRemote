# Dr. Dabber Switch 2 — BLE Protocol Notes

Derived by reading the official web app (`https://drdabber.app`, one Expo/React-Native-Web
bundle, downloaded 2026-12-11) as **reference only**. Nothing here is copied code; it is a
description of the wire format. Reference files live in `./reference/` and are not part of any build.

Confidence markers:
- **CONFIRMED (code)**: read directly from the web app's logic. This shows what the app *sends and
  parses*. It is not yet verified against your rig.
- **UNCONFIRMED**: inferred, partial, or not exercised by the web app. Test this on hardware first.

Nothing below has been tested on a real device. Everything is "confirmed" only in the sense that
the official client behaves this way.

---

## 1. Discovery / advertising

| Item | Value |
|---|---|
| Scan filter (Switch 2) | advertised service UUID `0000FEE7-0000-1000-8000-00805F9B34FB` (16-bit `0xFEE7`) |
| Scan filter (Switch Go, other product) | service `0x55E4`, not relevant to us |
| Name filter | none. The web app filters only on the service. The advertised name is user-settable (see §6.9). |

The web app tells the two products apart only by which product the user picked in the UI, not by
reading anything from the device. Our app targets the Switch 2 only.

---

## 2. GATT services and characteristics (Switch 2)

| Service | Characteristic | Props used by the web app | Purpose |
|---|---|---|---|
| `0000FEE7-…` (**"demo"/command service, the one actually used**) | `0000FEC1-…` | write **without response** | App → device commands |
| | `0000FEC2-…` | **notify** (also read) | Device → app status/data frames |
| `F56598FA-3FFA-41A7-9726-3FC69BAECA1D` ("primary") | `2C759C29-A73C-45AB-A799-31D6A032F6AF` | write w/o response | Alternate command channel. **UNCONFIRMED**: a build flag (`demoServiceActive = true`) makes the web app ignore it. It is probably the same protocol. |
| | `744C98FF-83C6-45D5-BD0C-52A50589215B` | notify | Alternate notify channel. Same caveat. |
| `E5C7A653-7E52-4B06-AF32-960455084AE3` ("ota") | `4CBBD40D-F1FA-4DBD-9BB5-36EC99D99A08` write, `739CB17A-1AEC-4232-A01A-A250D4C35F0D` read/notify | Dedicated OTA service. The current web app does **not** use it; OTA also runs over FEE7 (see §8). |
| `0000180A-…` Device Information | `2A00` name, `2A24` model, `2A25` serial, `2A27` hardware rev, `2A28` software rev, `2A29` manufacturer | read | Read once at connect, as UTF-8 strings with control characters stripped |
| `0000180F-…` Battery | `2A19` battery level | read | Declared in the app's constants but **not requested** by the web app. **UNCONFIRMED** whether the rig exposes it. Battery is normally taken from the status frame (§5.1). |

Note: the web app looks up `0x2A00` (Device Name) under the 180A service, which is unusual. It is
read and its value thrown away. Ignore it.

### Software revision string (`2A28`)
The format looks like `SW2-YYMMDD BBB`, for example `SW2-240824 001`:
- the first 10 characters (`SW2-YYMMDD`) are the **device firmware** revision
- the text after index 11 (`BBB`, e.g. `001`) is the **battery-board firmware** revision
- a leading `//` is stripped if present

---

## 3. Framing (all commands and notifications on FEC1/FEC2)

```
byte 0        : opcode
byte 1        : total frame length in bytes, including this header and the trailer
bytes 2..n-2  : payload
byte n-1      : opcode again (trailer = same value as byte 0)
```

- **No checksum, no CRC, no encryption, no authentication or pairing handshake** on the command
  channel. CONFIRMED (code): the web app connects, subscribes to notifications, sends a clock sync,
  and then accepts and sends commands.
- Multi-byte integers are **big-endian** (high byte first).
- The maximum frame size is 20 bytes (fits the default ATT MTU of 23).
- Exceptions to the trailer rule: some notifications (0xC1/C2/C3/C4) are parsed by slicing, and
  the trailer is not checked.

### Timing used by the web app (worth copying the behavior, not the code)
- All writes are **write-without-response**, with a 25 ms pause after each one.
- Device-setting writes (0xB9) are **debounced 250 ms** per setting and **rate-limited to one
  every 100 ms or more**, serialized through a queue. "Stop session" bypasses the debounce and
  cancels anything still pending.
- Multi-step preset writes wait 250 ms to 1000 ms between frames.

---

## 4. Connection sequence (what the web app does)

1. Connect to GATT and discover services.
2. Read the Device Information strings (model, serial, hardware rev, software rev, manufacturer).
3. Enable notifications on **FEC2**.
4. Send **Clock Sync** (0xB1, §6.1) with the current **UTC** time.
5. The device then pushes an "initial packet stack" by itself: status (0xA9), presets (0xA3/A5/A7),
   custom curves (0xAA/AB), analytics (0xA2), name (0xC1/C2), serial (0xC3), 0xC4, and others.
   The web app counts notifications and treats the stack as complete after an 0xC4 has arrived and
   at least 13 packets have been seen.
6. If a value is missing, the app can ask for analytics again with 0xB2.

---

## 5. Notifications (device → app, on FEC2)

| Opcode | Dec | Meaning |
|---|---|---|
| `0xA1` | 161 | Device date/time |
| `0xA2` | 162 | Usage analytics (includes **total dab count**) |
| `0xA3` | 163 | Preset temperature |
| `0xA5` | 165 | Preset heating profile |
| `0xA7` | 167 | Preset hold time |
| `0xA8` | 168 | Factory reset status |
| `0xA9` | 169 | **Live status** (battery, live temp, active preset, light, session…) |
| `0xAA` | 170 | Custom heat curve, points 1–3 |
| `0xAB` | 171 | Custom heat curve, points 4–6 |
| `0xAC` | 172 | Routed to the same handler as AA/AB but matches neither branch, so it is ignored. **UNCONFIRMED** meaning. |
| `0xC1` | 193 | Device name, part 1 |
| `0xC2` | 194 | Device name, part 2 |
| `0xC3` | 195 | Serial number |
| `0xC4` | 196 | 8-byte ASCII field, **UNCONFIRMED** meaning. It marks the end of the initial stack. |
| `0xE1` | 225 | Hardware status codes |
| `0xF1` | 241 | Cleaning-assist status |

### 5.1 `0xA9` Live status (the most important frame)

| Byte | Field | Encoding |
|---|---|---|
| 0 | `0xA9` | |
| 1 | length | |
| 2 | session temp shift | **signed int8** (two's complement), degrees. See §6.4. |
| 3 | active preset | 1–5 (0 may mean none) |
| 4–5 | unused | |
| 6 | light mode | 0–37, see §7 |
| 7 | session state | non-zero (`0xAA`) means a heat cycle is running. **UNCONFIRMED**: the exact set of values. |
| 8 | auto shut-off setting | minutes (1–60, 0 = off) |
| 9 | auto shut-off time remaining | **UNCONFIRMED** units |
| 10–11 | real-time temperature | uint16 BE, in the device's current display unit |
| 12 | temperature unit | `0x0F` (15) = °F, `0x0C` (12) = °C |
| 13 | session time remaining | seconds (single byte) |
| 14 | haptic feedback | `0xAA` = on, otherwise off |
| 15 | session extend | 0–9. Each step adds **10 s** to the hold (the official app computes time left as hold + 10 × extend). Device behaviour still to confirm on a rig. |
| 16 | **battery level** | percent, 0–100 |
| 17 | charging | `0xAA` = charging, otherwise not |
| 18 | light brightness | 0–100 |

### 5.2 `0xA2` Analytics. Byte 1 (length) selects the layout.

Length **20** (current firmware):

| Bytes | Field |
|---|---|
| 2–3 | favorite temp °F |
| 4–5 | favorite temp °C |
| 6–7 | **total heating cycles = total dab count** (uint16 BE) |
| 8–9 | most cycles in a single day |
| 10–11 | total charge cycles |
| 12 | favorite heating profile |
| 13 | favorite light mode |
| 14–15 | total time |
| 16–17 | total device resets |

Length **17 or 19** (older firmware): the same fields as above through byte 13, then 14–15 = device
resets, and (length 19 only) 16–17 = favorite hold time. In this format total time is 0.

Other analytics sub-frames, also sent with opcode 0xA2 and told apart by byte 1:
- len **7**: bytes 2–5 = total time (uint32 BE)
- len **11**: bytes 2–5 = total time, 6–9 = total operation time (uint32 BE)
- len **13**: bytes 2–11 = per-preset cycle counts for presets 1–5 (5 × uint16 BE)

Units of "total time" are **UNCONFIRMED** (probably seconds).

### 5.3 Presets
- `0xA3`: byte 2 = slot (0–5, where **0 is an internal/default slot** and 1–5 are user presets),
  bytes 3–4 = temp °F, bytes 5–6 = temp °C
- `0xA5`: byte 2 = slot, byte 3 = heating profile ID (§7.2)
- `0xA7`: byte 2 = slot, bytes 3–4 = hold time in seconds
- `0xAA` / `0xAB`: byte 2 = slot, then three points of `[tempF u16][tempC u16][time u8]`
  (bytes 3–17). 0xAA carries points 1–3 and 0xAB carries points 4–6.

### 5.4 Others
- `0xA1` date: bytes 2–3 year, 4 month, 5 day, 6 hour, 7 minute (UTC). The web app parses it and
  then does nothing with it.
- `0xA8`: byte 2 = factory-reset status code (**UNCONFIRMED** values).
- `0xC1` / `0xC2`: the name is ASCII bytes `[2 .. len-2]`. C1 starts the name and C2 appends to it
  and completes it.
- `0xC3`: serial is ASCII bytes 2–9, or 2–10 when byte 2 is `'G'` (0x47).
- `0xE1`: bytes 2..5 = device / battery / PCB / e-chamber status codes. **UNCONFIRMED** meanings;
  the web app stores them and its UI never reads them back.
- `0xF1`: byte 2 = cleaning assist (0 = idle?, 0xAA = active), byte 3 = time remaining.

---

## 6. Commands (app → device, write w/o response to FEC1)

### 6.1 `0xB1` Clock sync (sent at connect)
`B1 09 YY YY MM DD hh mm B1`, UTC time, year as uint16 BE.
Example for 2026-12-11 18:05 UTC: `B1 09 07 EA 0C 0B 12 05 B1`

### 6.2 `0xB2` Request analytics
`B2 04 FF B2`

### 6.3 `0xB3` Set preset temperature (**writes the stored preset**)
`B3 08 <slot> <tempF hi> <tempF lo> <tempC hi> <tempC lo> B3`
- slot 0–5 (the UI uses 1–5)
- The app sends **both** °F and °C, computing one from the other and rounding.
- Range: **250–650 °F / 121–343 °C**.

### 6.4 `0xB9` Device settings (one full-state frame)
Every setting change sends the **whole** frame, filled from the last known status with one field
changed:

```
B9 14 00 <preset> 00 00 <light> 00 <autoOff> <unit> <session> <haptic> <extend> <bright> <shift> 00 00 00 00 B9
idx: 0  1  2   3     4  5   6     7     8       9      10        11       12       13      14   15–18     19
```

| Byte | Field | Values |
|---|---|---|
| 3 | active preset | 1–5 |
| 6 | light mode | 0–37 |
| 8 | auto shut-off | 1–60 minutes; 0 is also accepted |
| 9 | temperature unit | `0x0F` = °F, `0x0C` = °C |
| 10 | session control | `0xAA` = **start heating**, `0x00` = stop |
| 11 | haptics | `0xAA` = on, `0x00` = off |
| 12 | session extend | 0–9 |
| 13 | light brightness | 0–100 |
| 14 | session temp shift | **signed int8**, −50…+50 |

Important caveats:
- **Byte 10 is resent on every settings write.** The web app sets it to `0xAA` when "session time
  remaining > 0", so changing the light during a session keeps the session running. We must do the
  same: always fill this byte from the live state, or a light change could stop (or start) a heat cycle.
- **Live temperature control (session temp shift)** is byte 14. The web UI changes it in **±5°**
  steps, clamps it to ±50, and also clamps it so that `preset temp + shift` stays within
  250–650 °F. It is a **temporary per-session offset** and does **not** modify the stored preset.
  This is exactly what the "realtime temp while in use" feature needs. The web app computes the
  clamp in °F. **UNCONFIRMED** whether the device interprets the shift in °F or in the current
  display unit.
- Starting a session resets the shift and extend to 0.
- The official app stops offering Extend once hold + 10 × extend would pass 90 s (`switch2HoldTimeLimits.max`).
  That's a limit in the app, not in the message format: with a 90 s preset, 3 extends would make 120 s.
  Rig Remote allows all 9. **UNCONFIRMED** whether the firmware honours a total above 90 s.

### 6.5 `0xB5` Set preset heating profile
`B5 05 <slot 1–5> <profileId> B5` (profile IDs in §7.2)

### 6.6 `0xB7` Set preset hold time
`B7 06 <slot 1–5> <secs hi> <secs lo> B7`, range **10–90 s**

The 90 s cap comes from the official app's input limits. The value itself is two bytes, so the
message can carry longer holds (e.g. 120 s = `00 78`). **UNCONFIRMED** whether the firmware accepts,
clamps or rejects values above 90. Rig Remote offers up to 120 s only behind Debug → "Allow holds
up to 120 s (experimental)", so it can be tested on real hardware.

### 6.7 `0xBA` / `0xBB` Custom heat curve (only when the profile is Custom = 0xF1)
Sequence: send `B5 … F1` (set the profile to Custom), wait 250 ms, send BA, wait 250 ms, send BB.
- `BA 13 <slot> [P1][P2][P3] BA`
- `BB 13 <slot> [P4][P5][P6] BB`
- each `P` = `tempF u16 BE, tempC u16 BE, time u8` (5 bytes). Unused points are all zeros.
  The points are sorted by `time` before sending.

### 6.8 `0xB8` Factory reset. **We will not expose this.**
`B8 04 FF B8`

### 6.9 `0xD1` / `0xD2` Rename device
- **Max 29 characters**, ASCII (the web UI validates `length ≤ 29`)
- `D1 14 <chars 0..16, zero-padded to 17 bytes> D1`
- wait 100 ms
- `D2 0F <chars 17..28, zero-padded to 12 bytes> D2`
- **UNCONFIRMED**: whether the new name only appears in advertising after a power cycle.

### 6.10 `0xC6` Cleaning assist
`C6 04 AA C6` = start, `C6 04 00 C6` = stop

### 6.11 `0xD3` / `0xD4` Write serial / model. **Never use these.**
These are factory or provisioning commands. They are documented only so we know to avoid them.

---

## 7. Enumerations

### 7.1 Light modes (byte value → name)
| ID | Name | ID | Name |
|---|---|---|---|
| 0 | Stealth (off) | 19 | Deck the Halls |
| 1 | Calm | 20–23 | *(no name in the app; UNCONFIRMED, possibly unused)* |
| 2 | Purple | 24 | Blue Cheese |
| 3 | Blue | 25 | Golden Goat |
| 4 | Cyan | 26 | Grape Ape |
| 5 | Green | 27 | Miami Vice |
| 6 | Yellow | 28 | Purple Urkle |
| 7 | Orange | 29 | Candy Corn |
| 8 | Red | 30 | Redrum |
| 9 | Pink | 31 | Skull & Bones |
| 10 | Cali Sunset | 32 | Witches Brew |
| 11 | Purple Haze | 33 | Jack-O-Lantern |
| 12 | Northern Lights | 34 | Poinsettia |
| 13 | Vegas Nights | 35 | Icicles |
| 14 | Blue Dream | 36 | Sleigh Bells |
| 15 | Strawberry Cough | 37 | Wintergreen |
| 16 | Florida Groves | | |
| 17 | Lime Light | | |
| 18 | Candy Cane | | |

IDs 2–9 are solid colors; 10 and above are animations.

### ⚠️ Light color: there is **no free RGB color command**
The protocol has only a mode ID (0–37) and a brightness level (0–100). I found no RGB, hue, or
color field anywhere in the client. A "color picker" can therefore only choose between the 8 solid
colors (IDs 2–9) plus brightness. **UNCONFIRMED** whether the firmware has a hidden RGB command. The
raw-command debug screen could be used to probe for one, but that is risky and I don't recommend it.

### 7.2 Heating profiles (per preset)
| ID | Name |
|---|---|
| `0xA1` 161 | Steady (default) |
| `0xB1` 177 | Ascent |
| `0xC1` 193 | Descent |
| `0xD1` 209 | Valley |
| `0xE1` 225 | Hill |
| `0xF1` 241 | Custom (uses the curve from §6.7) |

### 7.3 Limits (Switch 2)
- Temperature: 250–650 °F / 121–343 °C
- Hold time: 10–90 s (default 30)
- Auto shut-off: 1–60 min
- Session temp shift: −50…+50, in 5° steps in the UI
- Session extend: 0–9
- Brightness: 0–100

---

## 8. Presets: what the device stores

- **5 user slots (1–5)** on the device, plus slot 0 (internal/default, read-only in the UI).
- Each slot stores **temperature (°F and °C), heating profile, hold time, and an optional 6-point
  custom curve**.
- **The device does not store preset names.** There is no name field in any preset frame, so
  preset names must live only in our app's local database.
- The "active preset" is chosen with byte 3 of the 0xB9 settings frame.
- So "save preset" = write B3, then B7, then B5 (and BA/BB for Custom), each 250–1000 ms apart.
  "Load preset" = select it via B9, or read it from the A3/A5/A7 notifications.

---

## 9. Firmware update (OTA). Documented so we know what to avoid, and to implement only on explicit user action.

### 9.1 How the official app checks
- It fetches a JSON manifest:
  - main firmware: `https://drdabber.app/ota/switch2/production-v2.1.0.json`
  - battery-board firmware: `https://drdabber.app/ota/switch2/battery/production-v1.1.6.json`
- Manifest fields: `url` (the .bin), `version`, `description`, `checksum`, and `mandatory`.
  `checksum` is **SHA-256 of the .bin**. CONFIRMED: I downloaded the current image (192,844 bytes)
  and its SHA-256 matches. The web app never verifies it; our app does, before sending anything.
- Main firmware: the app compares the `YYMMDD` part of `SW2-YYMMDD` (manifest vs. device `2A28`).
  The manifest is newer → it offers the update.
- Battery firmware: plain string compare of `version` (e.g. `"001"`) against the battery revision.
- Today's manifests say `SW2-261202` and battery `001`, both with **`"mandatory": true`**. That
  flag, plus the update dialog running before the control screen appears, is why the official app
  blocks you until the check finishes.

### 9.2 Main firmware transfer (over **FEE7 / FEC1 / FEC2**, not the OTA service)
1. Download the .bin and pad it with `0xFF` to a multiple of 16 bytes.
2. Compute **CRC-16/CCITT-FALSE** (poly 0x1021, init 0xFFFF) over the padded image.
3. Start frame (20 bytes, `0xFF`-filled): ASCII `"ota start"` at 0, image length uint32 BE at
   bytes 10–13, CRC16 BE at 14–15.
4. Wait about 1 s. Then send data frames of 20 bytes: `[block index u32 BE][16 data bytes]`.
5. After every **128 blocks (2048 bytes)**, stop and wait for a notification on FEC2:
   6 bytes `"OK" + crcA u16 + crcB u16`. Both values must equal the CRC16 of all bytes sent so far.
   Otherwise abort. A 2-byte `"OK"` also continues the transfer.
6. Finish frame: ASCII `"ota finish"`, `0xFF`-padded to 20 bytes.

### 9.3 Battery-board firmware transfer (different framing)
- Pad the image to a multiple of 128 bytes.
- Start: ASCII `"startDownload"`, then length uint32 BE at bytes 14–17 and CRC16 at 18–19.
- Data: `[0x13, 0xC5, offset u16 BE, 16 data bytes]`.
- End: `[0x0D] + "finshDownload"` (typo as in the original).
- **UNCONFIRMED**: what happens when the image is larger than 20,000 bytes. The client then sends
  only the start frame, which looks unfinished.

### 9.4 Avoid by default
- Our app must **never** send a frame starting `ota start`, `startDownload`, or any OTA data frame
  unless the user has explicitly tapped "Install update" and confirmed. A broken OTA could brick
  the rig.
- The OTA service UUID `E5C7A653…` is not needed for normal control.

---

## 10. Things to verify on hardware (test plan, reads before writes)

1. Scan with the FEE7 filter, connect, and read the Device Information strings. **Read-only.**
2. Enable FEC2 notifications and log the raw hex. Check the A9 layout, especially battery % at
   byte 16 and temperature at bytes 10–11.
3. Check that A2 byte 6–7 (total cycles) matches the dab count in the official app.
4. Is the clock sync (B1) required before the device starts pushing data? **UNCONFIRMED.** First
   try without it; if nothing arrives, send B1 (it is harmless).
5. **First write:** brightness change via B9, with every other field copied from the last A9.
   Lowest risk.
6. Light mode change.
7. Session temp shift during an active session: check the °F vs. °C interpretation.
8. Preset temperature write (B3).
9. Rename (D1/D2).
10. Read 180F/2A19 to see if a standard battery characteristic exists.

---

## 11. Holiday light modes and firmware features (added after Phase 1)

- No changelog exists: `description` is `"N/A"` in every manifest, and only the latest image is
  published, so versions can't be diffed. The firmware image has almost no readable text (debug
  strings and the version `SW2-261202`).
- Holiday modes are numbered IDs the app sends (§7.1): Christmas = 18, 19, 34–37; Halloween = 29–33.
  The official app shows a seasonal subset. It currently lists the Christmas modes in its "Themes" tab
  and hides the Halloween ones, even though their IDs still exist. That suggests the **app** rotates
  them by season, and the rig may already contain all of them. UNCONFIRMED: whether older firmware
  ignores the newer IDs. Test by picking a holiday mode and watching the rig.
- IDs 20–23 have no name anywhere in the app (shown only when Debug is unlocked).
