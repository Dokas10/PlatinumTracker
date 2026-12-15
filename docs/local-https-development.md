# Local HTTPS Development (Phase 1A)

**Status:** The local HTTPS architecture and mkcert development workflow are approved. M1 configures Uvicorn native TLS startup and Android debug-only CA trust; each developer must generate and install their own local CA and certificate. Generated keys and certificates are never committed. This does not authorize production certificate/hosting decisions, live Steam/OpenID requests, external account connections, new infrastructure, or dependencies.

## Local HTTPS development

### Approved architecture

Each developer uses an individual local CA to issue a backend certificate with `10.0.2.2` in its IP Subject Alternative Name (SAN). Run the existing Uvicorn server with native TLS support. The Android app trusts this CA only through a debug-only network security configuration. Keep standard hostname/IP verification enabled and disable cleartext traffic completely. No HTTP fallback or certificate-validation bypass is allowed.

### Reproducible Windows developer setup

Use [mkcert](https://github.com/FiloSottile/mkcert), a developer-only certificate tool that creates an individual local CA and issues locally trusted certificates. It is not a backend or Android runtime dependency. From PowerShell, install it with Chocolatey, then create and trust the individual developer CA:

```powershell
choco install mkcert
mkcert -install
```

Chocolatey may require an elevated PowerShell session. `mkcert -install` updates the local developer's trust store; do not share that CA with other developers.

From PowerShell, obtain the CA directory and issue a leaf certificate for the emulator host alias (plus optional host-side names):

```powershell
mkcert -install
$caRoot = (mkcert -CAROOT).Trim()
New-Item -ItemType Directory -Force backend\dev-certs | Out-Null
mkcert -cert-file backend\dev-certs\platinumtracker.pem `
  -key-file backend\dev-certs\platinumtracker-key.pem `
  10.0.2.2 localhost 127.0.0.1
```

Keep `backend\dev-certs\` ignored and inspect the leaf certificate's SAN and validity dates before use:

```powershell
keytool -printcert -v -file backend\dev-certs\platinumtracker.pem
```

Confirm the SubjectAlternativeName includes the IP address `10.0.2.2` and check the validity dates. A JDK with `keytool` is required for this inspection. For the Android app, copy only `$caRoot\rootCA.pem` to a developer-local, ignored debug resource:

```powershell
New-Item -ItemType Directory -Force android\app\src\debug\res\raw | Out-Null
Copy-Item "$caRoot\rootCA.pem" android\app\src\debug\res\raw\local_dev_ca.pem
```

Configure the debug manifest to reference a debug-only Network Security Configuration and set `android:usesCleartextTraffic="false"`. Its trust anchors should contain only `@raw/local_dev_ca`; leave normal hostname/IP verification enabled. Do not include this CA resource or trust configuration in release builds.

The generated resource directory and CA file must be ignored by Git. The debug-only XML configuration should have this shape:

```xml
<network-security-config>
    <base-config cleartextTrafficPermitted="false">
        <trust-anchors>
            <certificates src="@raw/local_dev_ca" />
        </trust-anchors>
    </base-config>
</network-security-config>
```

The debug manifest references it with `android:networkSecurityConfig="@xml/network_security_config"` and sets `android:usesCleartextTraffic="false"`. Do not add a custom trust manager or hostname verifier. The release manifest/resource set must not reference or package the developer CA.

If a browser/custom tab must visit the local HTTPS callback, install only the public `rootCA.pem` in the disposable emulator's user CA store: copy it with `adb push "$caRoot\rootCA.pem" /sdcard/Download/platinumtracker-dev-ca.pem`, then use the emulator's Settings certificate-install flow for a CA certificate. Android app API traffic must still rely on the debug-only Network Security Configuration, not broad user-CA trust. Remove the emulator's user CA when replacing the CA or disposing of the development emulator.

### Start and troubleshoot local HTTPS

From the repository root, start the backend with:

```powershell
.\backend\run-https.ps1
```

The script uses Uvicorn's native TLS support, binds to `127.0.0.1:8000`, and requires both local certificate files. Defaults are `backend\dev-certs\platinumtracker.pem` and `backend\dev-certs\platinumtracker-key.pem`. Override them for a developer-local layout with `PLATINUM_TRACKER_TLS_CERT_FILE` and `PLATINUM_TRACKER_TLS_KEY_FILE`; relative paths are resolved from `backend`. Missing files produce an explicit setup error. The script never starts Uvicorn without both TLS arguments and never falls back to HTTP. It uses the repository's existing backend virtual environment when present, otherwise `python` from PATH.

After startup, verify `https://10.0.2.2:8000/health` from the Android emulator. `10.0.2.2` maps to the host's loopback interface; use the certificate name with the matching IP SAN. A connection failure usually means the backend is stopped, the emulator URL/port is wrong, or host firewall policy blocks access. A trust failure means the public local CA is missing or stale in the ignored debug resource (and, if a browser/custom tab must visit the backend callback, in the disposable emulator's user CA store). A hostname failure means the requested IP/name is absent from the certificate SAN; renew the leaf using the existing CA with the correct SAN. Do not bypass chain validation or hostname/IP verification to troubleshoot.

If mkcert is unavailable, install it with the Chocolatey commands above before generating certificates. Do not substitute another certificate tool, commit generated material, or run certificate generation as part of Gradle or application builds.

Set the Android debug base URL to `https://10.0.2.2:8000/`. The emulator maps `10.0.2.2` to the host loopback; the issued certificate's IP SAN must match that URL exactly. The debug manifest trusts only the local CA through the debug-only Network Security Configuration; the main manifest disables cleartext traffic, and the release variant does not include that config or the ignored CA resource.

Keep both `rootCA-key.pem` (under the directory reported by `mkcert -CAROOT`) and the backend leaf private key on the developer's machine, protected by that account's OS permissions and disk encryption. Never copy either private key into the repository, debug APK, emulator, shared drive, or logs. Only the public root certificate may be copied to the debug resource or emulator. Do not share a developer's CA with other developers.

Renew the leaf certificate before it expires by rerunning the issuance command with the existing CA; this rotates the backend key/certificate without changing the trusted CA. If the CA changes, install the new CA with `mkcert -install`, copy its public `rootCA.pem` over the ignored Android debug CA resource, rebuild the debug app, and remove the old CA from the host and emulator trust stores. If the CA is lost or compromised, replace it using mkcert's supported local-CA reset process and issue a new leaf. Never reuse or distribute a compromised CA key.

This approach works with the emulator's `10.0.2.2` mapping, retains standard certificate-chain and hostname/IP checks, and requires no public domain, tunnel, or hosted certificate. Its costs are per-developer CA setup and emulator/debug trust configuration. A self-signed leaf makes renewal and browser trust awkward; trusting all user-installed CAs or bypassing validation is broader and weaker. Production certificates and hosting remain separate deployment decisions.

### Required implementation changes

The debug backend URL now uses `https://10.0.2.2:8000/`. The main manifest disables cleartext traffic, and the debug-only manifest adds the local-CA network security configuration. The public CA resource is developer-local and ignored; the release manifest and resource set do not include it. Standard certificate-chain and hostname/IP verification remain enabled with no custom trust manager, hostname verifier, or fallback. Production URL, certificate, and hosting configuration remain separate deployment decisions.
