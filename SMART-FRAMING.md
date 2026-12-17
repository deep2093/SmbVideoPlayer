# Smart framing (Videos banner)

Each banner picture is placed so that faces are seen: not cut off, and not behind the tabs, the title or the buttons. On
from the start; Settings > Videos banner > Smart framing turns it off. Without a sure face the picture stays in the middle.

## How it works

1. `BannerFacesAhead` looks at all of a round's pictures (up to five) while the first is showing, one after the other, off
   the main thread, and then at the first of the next round (Shuffle). It only reads picture files that are already on the
   device: no request to the drive or the server.
2. `BannerFaces.look` brings a picture down to 320 pixels on its longest side; `FaceFinder` says where the faces are.
3. `BannerFocusCache` keeps the places (never pictures or names) in `cacheDir/banner-faces-v1`, so a picture is looked at
   once. A changed picture has another id and is looked at again.
4. `smartBannerPosition` compares the 201 places "Adjust banner" offers and takes the best. The largest faces count most,
   eyes and mouth are kept clear first, half a face costs more than none, and small moves are preferred.
5. `BannerGuides` says what lies over the picture. It follows from the layout alone and nothing is measured on screen, so a
   picture has one place and is in it before it slides in. A picture known from an earlier day is not drawn until its
   place has been read (a frame or two). If its faces are found while it shows, it moves once, softly; so it does when a
   notice above the page changes the banner's height.

A place set by hand in "Adjust banner" wins, the middle too ("Center picture"); "Reset to automatic" gives it back.

## Why YuNet, and why without OpenCV (measured 2026-12-18)

| | Added to the arm64 app | Sends anything |
| --- | --- | --- |
| Google ML Kit (bundled) | 11.8 MiB (the hand-over's figure) | device and app details, an install id; no supported way to stop it found |
| OpenCV 4.12.0 with YuNet | 23.5 MB, and a second `libc++_shared.so` beside the player's | no |
| YuNet worked out by `FaceFinder.kt` | 0.2 MB | no |

YuNet is five kinds of sums over 51,000 numbers, so the app does them itself. Checked against OpenCV's own
`FaceDetectorYN` on 49 NASA pictures (Android 16 emulator): the same 87 faces in the same pictures, edges within 0.00002 %.
80 ms a picture there in a debug build, against OpenCV's 4 ms: once for each picture and in the background. Not yet timed
on a phone.

`SURE` is 0.7: rocket smoke (0.65), a nebula (0.51) and a hand (0.64) scored less, all clear faces more.

## What it does not do

- It moves the picture only where there is some to spare; it cannot bring back what is not in it.
- Between one face at the edge and a group it takes the group. "Adjust banner" is there for that.
- App files before 1716 kept no note of a picture put back in the middle by hand, so those are placed automatically now.
  "Center picture" pins the middle for good.
- Faces turned far away or very small are missed. Cards, folders and Nightwave's posters on a phone are as before.

`tools/yunet/export_weights.py` makes `yunet_2023mar.f32` again from OpenCV Zoo's file.
