## Summary

<!-- What does this PR change and why? -->

## Related Issue

<!-- Closes #... (if applicable) -->

## Testing

- Device / Android version tested on:
- TV model / Android TV version tested on:
- What was verified:

## Checklist

- [ ] Built cleanly with `./build.sh` and `./build.sh --unsigned` (or `build.ps1`)
- [ ] Zero new external dependencies (pure Java 8 + raw `android.jar`)
- [ ] Safe for `minSdk 21` (API-gated calls checked, R8 rules verified)
- [ ] New strings added to both `res/values/strings.xml` and `res/values-ru/strings.xml`
- [ ] No unintended changes to haptic recipes or UI layout
- [ ] Changes follow [CONTRIBUTING.md](CONTRIBUTING.md) and [FOR_AGENTS.md](FOR_AGENTS.md)
