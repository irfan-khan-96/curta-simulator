# Curta Type II Simulator (JavaFX)

A behavioural simulator of the Curta Type II mechanical calculator.

## Machine model

| Part | Type II | Simulated behaviour |
|---|---|---|
| Setting sliders | 11 | Digits 0–9; slider 1 = units |
| Result register | 15 places | Continuous tens-carry, modulo 10^15 (negative results show as complements, e.g. 34 − 81 → 999…953) |
| Revolution counter | 8 places | Continuous tens-carry, modulo 10^8 |
| Carriage | 8 positions | Position p enters the setting ×10^(p−1) and steps counter place p; setting digits beyond place 15 are lost |
| Crank | down / pulled up | Additive / subtractive turn (red collar shows when pulled up) |
| Reversing lever | normal / reversed | Normal: additive +1, subtractive −1. Reversed: the opposite (for division) |
| Clearing lever | sweep | Clears result, counter, or both (full turn); sliders are cleared separately |
| Decimal markers | per register | Affect the reading only, never the arithmetic |

Interlocks: while the crank or clearing lever is moving, the carriage, crank mode, lever and sliders are locked. Quick repeated turns are queued (up to two ahead).

## Run

```powershell
.\run.ps1
```

or `gradlew run` with `JAVA_HOME` pointing at a JDK 17. Tests: `gradlew test`.

## Windows .exe

Download `CurtaSimulator-<version>-windows.zip` from the Releases page, unzip it anywhere and run
`CurtaSimulator\CurtaSimulator.exe`. It bundles its own Java runtime, so nothing needs to be installed.

To build it yourself (JDK 17 required for `jpackage`):

```powershell
.\gradlew.bat packageZip
```

- `build\jpackage\CurtaSimulator\CurtaSimulator.exe` — portable application folder
- `build\distributions\CurtaSimulator-1.0.0-windows.zip` — the same folder, zipped

The icon is `packaging\curta.ico`.

## Using it

- **Sliders**: drag a knob, click a digit, scroll over a slot, or type a value (e.g. `8549.2`) and press Enter.
- **Crank**: click the crank, press Space, or use *Turn crank*.
- **Keys**: ←/→ carriage up/down · ↑/↓ crank pulled up/pushed down · R reversing lever · Del clear both · Ctrl+Z undo · F1 guide.
- Click a result or counter wheel to place that register's decimal marker; click a slider number for the setting marker.
- Help → Operating guide has worked examples of multiplication, short-cut multiplication and division.

## Layout

- `curta.model` – the machine (`CurtaMachine`), journal, formatting, number parsing. No JavaFX dependency.
- `curta.ui` – the carriage top view (`CarriageView`), sliders (`SettingPanel`), controller with interlocks, main window and guide.
