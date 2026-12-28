# SuperLogin (renamed from BayonLogin) + KH-Protocol Obfuscation

## What changed
- All `BayonLogin` / `bayonlogin` renamed to `SuperLogin` / `superlogin`
- Package: `dev.dynastudio.superlogin`
- Admin command alias: `/sl` (was `/bl`)
- Version kept at 1.2.0

## KH-Protocol protection (included)
The `obf-plugin` module uses the supplied `Protection.java` as `ObfMojoFinal.java` (Maven requires the public class name to match the source filename).

It runs automatically on `mvn package` and does:

1. **Class rename** — every `.class` is renamed to invisible Unicode names (Hangul filler / zero-width chars)
2. **Strip Maven fingerprint** — removes `META-INF/maven/**`, Built-By, Build-Jdk, Created-By, etc. from the Manifest
3. **Encrypt URL / API strings** — any string matching `^(https?://|wss?://).*$` is XOR + Base64 encrypted with a random key per build, and a tiny helper class decrypts at runtime

## Build

```bash
# From the SuperLogin-project root
mvn clean install
```

Order:
1. Builds `kh-protocol-obf` plugin
2. Builds SuperLogin, shades dependencies, then runs the obfuscator
3. Output: `superlogin/target/superlogin-1.2.0-obf.jar` (and the original is deleted / replaced)

## Manual obfuscate only
If you already have a jar:

```bash
mvn com.name:kh-protocol-obf:1.0.0:obfuscate \
  -DsourceJar=/path/to/your.jar \
  -DtargetJar=/path/to/your-obf.jar
```

## Requirements
- Maven 3.8+
- JDK 11+ (for the plugin), JDK 21 for SuperLogin itself


## Faster builds

- First build (downloads dependencies): `mvn -T 1C clean install`
- Later builds (incremental): `mvn -T 1C package`
- Fastest repeat build when dependencies are already cached: `mvn -o -T 1C package`
- `clean` is intentionally not the default goal, so unchanged outputs can be reused.
- The obfuscator uses faster ZIP compression and streams non-class resources.


## GitHub Actions

The workflow at `.github/workflows/build.yml` builds the project automatically on pushes and pull requests to `main` or `master`, and can also be started manually from the Actions tab (`workflow_dispatch`). It uses Java 21 and uploads the generated JAR files as the `SuperLogin-JAR` artifact.
