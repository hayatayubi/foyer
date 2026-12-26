# Foyer

See who's at the door without leaving what you're watching. When someone presses your Ring doorbell, the camera pops
up in the corner of your Google TV. Press OK for full screen, or Back to carry on.

![Someone rings while a film is playing, and the front door appears in the corner](docs/foyer.gif)

*Drawn demo, not real camera footage.*

> Foyer is an independent app. It isn't made, approved or supported by Ring or Amazon, and it uses the same unofficial
> connection as open-source projects like [ring-client-api](https://github.com/dgreif/ring). Ring could change
> something and break it at any time. If you need alerts you can rely on, keep the Ring app on your phone.

## Install

**On the TV:** install *Downloader* from the Play Store, open it and enter

    github.com/hayatayubi/foyer/releases/latest/download/foyer.apk

**From a computer:** download `foyer.apk` and `install.sh`, put them in the same folder, and run
`./install.sh <tv-ip:port>` with the address from *Developer options > Wireless debugging*.

`foyer.apk` is for most TVs and streamers, including the Chromecast with Google TV. If your device says it isn't
compatible, use `foyer-arm64.apk`.

## Set up

1. Open Foyer and sign in with your Ring account. Ring sends a code to check it's you.
2. Choose **Open Settings**, select **Foyer** and turn it on. This is what lets the pop-up show over other apps.
   The TV gives its standard warning that the app can collect what you type. Foyer doesn't: it asks for no typing,
   no screen content and no events ([see for yourself](app/src/main/res/xml/popup_service.xml)).
3. Press **Send a Test Ring**.

If your TV has no such setting, allow the pop-up from a computer instead:
`adb shell appops set com.hayatayubi.doorbell SYSTEM_ALERT_WINDOW allow`

## Good to know

- **It runs entirely on the TV.** No hub, home server or cloud service of its own.
- **It's small.** The download is about 8 MB, and it sits quietly in the background until someone rings.
- **It respects the doorbell's battery.** Live view closes itself, even if you leave it open.
- **It needs a Ring doorbell** and Android TV 8 or later. The TV has to be on; it won't wake one that's off.

See [PRIVACY.md](PRIVACY.md) for what is stored and where.

## Build

    ./gradlew :app:testDebugUnitTest :app:assembleRelease

Without a signing key in `keystore/`, builds use the debug key. `tools/fake-ring.mjs` is a pretend Ring for trying
debug builds without a doorbell.

Foyer uses [WebRTC](https://webrtc.org), [OkHttp](https://square.github.io/okhttp/) and the
[Inter](https://rsms.me/inter/) typeface.
