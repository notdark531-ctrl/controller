# PhonePad - phone as a Bluetooth gamepad for your laptop

An Android app that shows a full-screen touch controller (two sticks, D-pad, A/B/X/Y,
LB/RB/LT/RT, Select/Start). Over Bluetooth, your laptop sees the phone as a normal
HID gamepad, so no software is needed on the laptop. Works with any game that
supports controllers (Windows, Linux, macOS).

## Build and install

1. Install Android Studio (free) and open the `PhonePad` folder. Let it sync Gradle
   (it creates the Gradle wrapper automatically).
2. Plug in your phone (USB debugging on) and press Run, or use
   Build > Build APK(s) and copy the APK to your phone.

Requires Android 9 (API 28) or newer.

## First-time pairing

1. Open PhonePad and allow the Bluetooth permissions.
2. Tap **Pair** (makes the phone discoverable for 5 minutes).
3. On the laptop: Bluetooth settings > Add device > choose your phone.
4. Back in PhonePad, tap **Connect** and pick the laptop from the list.

Next time, just open the app and tap **Connect**.

## Testing

On Windows, press Win+R and run `joy.cpl`, or open https://hardwaretester.com/gamepad
in a browser. Move the sticks and press buttons to see them respond.

## Button map

A, B, X, Y = buttons 1-4, LB/RB = 5/6, LT/RT = 7/8, Select/Start = 9/10.
D-pad is a hat switch. Left stick = X/Y axes, right stick = Z/Rz axes.
(Games using XInput only may need a mapper such as Steam Input or x360ce, because
this is a generic HID gamepad, not an Xbox controller.)

## Notes

- The phone must act as the Bluetooth HID device, which a few phone brands restrict.
  Pixel, Samsung, OnePlus and most others work.
- Stick clicks (L3/R3) are reserved in the layout but not wired to a touch target yet.
- Files: `HidGamepad.kt` (Bluetooth HID + report descriptor), `ControllerView.kt`
  (touch UI), `MainActivity.kt` (permissions, pairing, connect).
