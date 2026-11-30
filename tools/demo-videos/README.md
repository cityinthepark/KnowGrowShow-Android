# Demo videos

The silent clips in `app/src/main/assets/demo/` (Welcome and Settings > Feature Guide) are recorded from the app
on a throwaway emulator and composited here. Needs Python 3 with Pillow, ffmpeg and the Android SDK (macOS fonts).

Never point this at a device with real data: every clip wipes the app (`pm clear`) and the gallery.

1. Create and boot the recording emulator (1080x2400):
   `avdmanager create avd -n kgs_demo -k "system-images;android-36;google_apis_playstore;arm64-v8a" -d medium_phone`
   then `emulator -avd kgs_demo -port 5580 -no-window -no-audio`.
2. Install the debug app and the typing helper: `./gradlew :app:installDebug`, `typer/build.sh /tmp/typer`.
3. `./record_all.sh OUT "en:moments zh-Hans:moments"` (clips are the functions in `scenes.py`).
4. `./render_all.sh OUT` writes `demo_<id>[_full][_zh-Hans|_zh-Hant].mp4` into the app's assets.

`scenes.py` holds what is tapped and the captions; `render.py` the camera, cursor and caption style.
The `churchImport` and `youtubeSermon` clips need the network. `assets/` comes from `make_note_photos.py`.
