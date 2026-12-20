# Curta Type II Simulator

A hands-on simulator of the Curta Type II mechanical calculator, built with JavaFX. Set the sliders, turn the crank, shift the carriage and clear with the lever — by hand, with mechanical sounds.

![Curta Type II Simulator](docs/screenshot.png)

## Features

- Faithful Type II: 11 sliders, 15-digit result, 8-digit counter, 8 carriage positions
- Hand-operated crank with ratchet, add/subtract via the pull-up crank, counter reversing lever
- Twistable carriage; the clearing lever lifts it and wipes each wheel it passes
- Carries ripple wheel by wheel, and the crank gets heavier while they do
- Top and side views; turn the machine in your hand to reach every part
- Sliding decimal-marker buttons; studio, walnut or felt desk surface
- Optional assist panel with readings, typed entry and a journal (F2)

## Download

Get `CurtaSimulator-<version>-windows.zip` from [Releases](../../releases), unzip it and run `CurtaSimulator.exe`. Java is bundled.

## Build

Requires JDK 17.

```powershell
.\gradlew.bat run          # run
.\gradlew.bat test         # tests
.\gradlew.bat packageZip   # Windows .exe + zip in build\
```

Help → Operating guide (F1) walks through addition, multiplication and division.
