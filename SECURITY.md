# Security Policy

## Security Model

Tenaya Remote communicates strictly over your local network using Android TV Remote Protocol v2 (`_androidtvremote2._tcp`):

- **Transport:** Mutual TLS (TLS 1.2) using a locally generated RSA-2048 X.509 client certificate stored in app-private storage (`0600`).
- **Server identity:** Trust-On-First-Use (TOFU) SHA-256 certificate pinning tied to the TV's hardware/certificate identity.
- **Zero telemetry:** The app makes no external internet connections and bundles zero third-party SDKs.

## Reporting a Vulnerability

If you find a security issue (for example, TLS verification bypass, certificate pinning flaw, or unintended Intent/Broadcast exposure):

- **Do not** open a public issue with exploit details.
- Report it privately via GitHub Security Advisories (**Security -> Advisories -> Report a vulnerability**).
- Include reproduction steps, affected version, and Android version.
