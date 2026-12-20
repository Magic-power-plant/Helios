# Verifying an addon

Run the repository build with:

```powershell
.\gradlew.bat build --no-daemon --no-problems-report
```

The repository retains local regression and client-probe facilities under
`tests/`, but they are intentionally excluded from `build` and CI. Runtime API
behavior must still be verified with an external Forge client and addon fixture.

Compile the source examples with:

```powershell
.\gradlew.bat compileAddonExamples --no-daemon --no-problems-report
```
