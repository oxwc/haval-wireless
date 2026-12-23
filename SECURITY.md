# Security

If you find a security issue that affects users, please report it privately using **Security -> Advisories -> Report a vulnerability** on GitHub rather than opening a public issue.

## Scope

- The app runs in user space (`/data`). It does not write to system, vendor, boot, or vehicle ECU partitions.
- The target head unit runs Android 9 (`S018A02XKN17011`). Findings that only apply to newer Android versions are out of scope unless they show a real bug on Android 9.
- The committed `deps/` extractions are shared build inputs, not credentials.
