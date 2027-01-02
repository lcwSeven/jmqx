# Security Policy

## Supported Versions

| Version | Supported |
| :--- | :--- |
| `1.2.x` | Yes |
| `< 1.2.0` | No (please upgrade to `1.2.x`) |

## Reporting a Vulnerability

**Please do not report security vulnerabilities through public GitHub issues or pull requests.**

Instead, report them privately using GitHub Security Advisories:

1. Go to the **Security** tab of [lcwSeven/jmqx](https://github.com/lcwSeven/jmqx/security/advisories).
2. Click **Report a vulnerability** and submit:
   - Affected JMQX version and deployment topology (standalone / Core + Replicant cluster).
   - Steps to reproduce or proof-of-concept details.
   - Potential impact and any suggested remediation.

### Response Timeline

- **Acknowledgement**: within 3 business days.
- **Triage & Assessment**: within 7 business days.
- **Fix & Disclosure**: coordinated privately until a patched release is available.

## Production Security Hardening

When deploying JMQX in production:

- Set an explicit strong admin console password via `-Djmqx.admin.auth.password` (or `JMQX_ADMIN_PASSWORD` in Docker Compose).
- Enable TLS/mTLS for MQTT (`8883`), WebSocket (`8084`), and the Admin Console (`18081`).
- Never expose the Admin Console (`18081`), metadata RPC (`7800`), cluster message (`7900`), or Raft (`17800`) ports to untrusted networks.
- Run containers as the default unprivileged `jmqx` user (`uid 1000`).
- Refer to the [Configuration Reference](https://lcwseven.github.io/jmqx/docs.html#config) and [Security Guide](https://lcwseven.github.io/jmqx/docs.html#security) for additional controls.
