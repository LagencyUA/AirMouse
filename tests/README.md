# Tests

Small console programs, not a unit test framework. Each one compiles the real source files of the project
(no copies), so they stay in sync with the code.

| folder | what it checks | needs |
|---|---|---|
| `HostCompile` | the non-UI host code compiles on any OS | dotnet |
| `MotionSim` | the motion pipeline (client -> Wi-Fi jitter -> host smoothing -> SendInput) old vs new | dotnet |
| `MotionResumeSim` | the first moments of a stroke after a pause, with and without "still here" samples | dotnet |
| `KeyComboPolicy` | the key combination rules are identical in C# (host) and Kotlin (app) | dotnet, kotlinc, java |
| `ProtocolInterop` | the encrypted login: C# host side against the Kotlin phone side over a real socket | dotnet, kotlinc, java |

`run.sh` files are for Linux, macOS, WSL or Git Bash. Not covered (needs a device or Windows): the UI of both
apps, the tray menu, real Wi-Fi behaviour, sensors.
