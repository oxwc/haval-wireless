# Contributing

Pull requests and issues are welcome.

## Build locally

Requires the Android SDK (`build-tools/35.0.0`, `platforms/android-34`). The stock extractions (`deps/AndroidAuto.apk` and `deps/libautoreceiver_jni.so`) are committed so you do not need a head-unit dump.

```sh
cd wireless-aa
./build.sh
# output: build/wireless-aa.apk
```

## Guidelines

- Keep one change per branch with short, clear commit messages (`area: what changed and why`).
- Do not commit built APKs or local vehicle dumps.
- When changing user-visible behaviour, bump `versionCode` and `versionName` in `wireless-aa/AndroidManifest.xml` and update `README.md`.
- CI must pass before merge. Every PR produces a built APK artifact to test on a parked head unit.

## Releases

Push a `v*` tag and the release workflow builds and publishes `wireless-aa-<tag>.apk`.

## Licence

MIT. By contributing, you agree your contribution is released under the same terms.
