# Wristline link, version 1

The **watch** is the GATT server and advertises. The **iPhone app** is the central.

| Item | UUID | Access |
| --- | --- | --- |
| Service | `8F1D0001-6C2B-4E57-9A3E-2B7C5D1E4A60` | |
| To watch | `8F1D0002-6C2B-4E57-9A3E-2B7C5D1E4A60` | write with response, encrypted |
| From watch | `8F1D0003-6C2B-4E57-9A3E-2B7C5D1E4A60` | notify, encrypted |

Encrypted access is what makes iOS show its pairing prompt. The same bond then lets
the watch read Apple's own services (ANCS for notifications, AMS for music) on the iPhone.

## Frames

A message is UTF-8 JSON, split into frames of one header byte plus payload.

- bit 7: first frame, bit 6: last frame, bits 0-5: sequence number, from 0, modulo 64
- A receiver drops a partial message on a sequence gap and waits for the next first frame.
- A message is at most 65536 bytes.

`vectors.json` holds examples that both test suites check.

## Messages (`t` is the type; times are epoch seconds)

| Direction | `t` | Fields |
| --- | --- | --- |
| to watch | `hello` | `v`, `time`, `tz` (seconds from UTC) |
| to watch | `prefs` | `notify`, `calls`, `health` (booleans), `blocked` (bundle ids) |
| to watch | `status.get` | |
| to watch | `find` | `on` |
| to watch | `health.ack` | `upTo` |
| to phone | `hello` | `v`, `id` (random install id), `model`, `os`, `app` |
| to phone | `status` | `battery`, `charging`, `freeMB`, `totalMB`, `ancs`, `ams`, `finding`, `time`, `tz`, `missing` (permission names) |
| to phone | `find.phone` | `on` |
| to phone | `app.seen` | `id`, `name` |
| to phone | `health` | `items`: `[id, kind, start, end, value]`, `more` |

Health kinds: `steps`, `distance` (m), `hr` (bpm). The watch deletes samples only once
`health.ack` arrives, and the phone ignores ids it already has, so resending is safe.
