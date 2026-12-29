**Made by Maxi and Dżipiti Kapela**

First publicly distributed SilentGallery beta, signed with the permanent SilentGallery release certificate. Encrypted offline vault for photos, video, audio, text and notes; encrypted .sg backups; no INTERNET permission.

- Android 12+ (minSdk 31), tested upstream on Android 13/15/17 emulators.
- Package: `pl.silentgallery.beta1`; versionCode 5.
- APK payload identical to the audited test APK; fresh JVM, stress, interruption and media tests passed.
- Still a beta: physical-phone testing remains open. Use spare files and keep original deletion disabled.
- If you installed Astra's test-signed beta, back up and verify recovery first: Android cannot update it in place with a different signature. An older alpha with a different package can coexist; restore .sg into the empty beta.
- Future updates retain the package and certificate and increase versionCode. No private signing key on the phone.
- Release certificate SHA-256: `f66d3747792f50b1af12f754577fd217ae78e854a7ff2f3397ae3a6847f984a1`.
- [Source, audit, build and migration documentation](https://github.com/dziurawiec77/SilentSuite/tree/7b549640871a37042e65654a189e459156f6baf4/SilentGallery).
