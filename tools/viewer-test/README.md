# Testing taps and zoom in the photo viewer

- `mock.py <port>`: a made-up server with one trip and 24 photos. Put eight photos beside it as `pics/0.jpg` to `pics/7.jpg`,
  and a build of the website as `web/` for the share page `/s/demo`. An emulator reaches it on `10.0.2.2`.
- `Gest.java`: one and two finger gestures with exact times on an Android emulator. Build with `javac` and `d8`, push the dex
  and run it with `app_process`.
- `Tik.swift`: a UI test for the iPhone app (its own project, a UI test target without an app to test). It opens a photo, double
  taps, swipes and pulls it down. `pinch(withScale:)` is far off: use a two finger path with places of your own.
