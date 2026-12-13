# Demo database restore rehearsal

The Beta gate requires a restore of the file-backed H2 database used by the
`demo` profile. This procedure exercises configuration rollback under D-18.
Run it in a fresh directory with fictitious patients and the simulated SSO, HCE
and PACS. Keep the application bound to localhost. The application opens
`./data/radio.mv.db` relative to its working directory.

## Prepare a matching build and database

1. For a released configuration, check out its exact `cfg-iter0N` tag and build it
   with `mvn -B clean verify` on Java 17. For the Beta rehearsal, use the exact
   commit of `release/0.7.0-beta.1` and record that SHA alongside the backup.
2. From a new, empty rehearsal directory, start the jar in the foreground.
   The example uses port 18767. Keep the same working directory on every restart.

   **Windows (PowerShell)**

   ```powershell
   $jar = (Resolve-Path 'PATH-TO-THE-BUILT-RADIO-APP-JAR').Path
   $rehearsalDir = Join-Path $env:TEMP ('sescam-restore-' + [guid]::NewGuid().ToString('N'))
   New-Item -ItemType Directory -Path $rehearsalDir | Out-Null
   Set-Location $rehearsalDir
   java -jar $jar --spring.profiles.active=demo --server.address=127.0.0.1 --server.port=18767
   ```

   **Linux and macOS (Bash)**

   ```bash
   start_rehearsal() {
     jar='/absolute/path/to/the-built-radio-app.jar'
     rehearsal_dir=$(mktemp -d "${TMPDIR:-/tmp}/sescam-restore.XXXXXX") || return 1
     cd "$rehearsal_dir" || return 1
     printf 'Rehearsal directory: %s\n' "$rehearsal_dir"
     java -jar "$jar" --spring.profiles.active=demo --server.address=127.0.0.1 --server.port=18767
   }
   start_rehearsal
   ```

3. Use Admissions to register a fictitious patient, a demo physician to
   prescribe a test, Admissions to book it, and the patient to confirm it.
   Once the appointment starts, record the execution as the prescribing physician
   and sign a report. As an administrator, look up the patient's audit entries.
4. Record the request and appointment IDs, execution, signed report version and
   audit entries. The worklist can find the appointment by date even after it has
   been performed. The patient history should show the signed report.

### Advance the clock in the rehearsal process

Prefer a same-day slot you can wait for when the demo policy and agenda allow
it. If waiting is impractical, use the test-only Spring clock from the
[CFG-04 regression](cfg-04-regression.md#local-test-clock) and disclose it in
the result.
Work from the empty rehearsal directory. Extract the built jar with
`jar xf $jar`, create `fixture/`, and save this source as
`fixture/RestoreClockConfiguration.java`. Keep the fixture directory outside
the release source tree.

```java
package es.uclm.sescam.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RestoreClockConfiguration {
    @Bean
    Clock restoreClock() {
        return new Clock() {
            public ZoneId getZone() {
                return ZoneId.of("Europe/Madrid");
            }

            public Clock withZone(ZoneId zone) {
                return Clock.offset(Clock.system(zone), Duration.between(Instant.now(), instant()));
            }

            public Instant instant() {
                try {
                    Path offset = Path.of("offset-seconds.txt");
                    return Instant.now().plusSeconds(Long.parseLong(Files.readString(offset).strip()));
                } catch (java.io.IOException error) {
                    throw new java.io.UncheckedIOException(error);
                }
            }
        };
    }
}
```

**Windows (PowerShell)**

```powershell
Set-Content -LiteralPath 'offset-seconds.txt' -Value 0 -Encoding ascii
javac -cp "BOOT-INF/classes;BOOT-INF/lib/*" -d fixture fixture/RestoreClockConfiguration.java
java -cp "BOOT-INF/classes;BOOT-INF/lib/*;fixture" es.uclm.sescam.app.RadioApplication --spring.profiles.active=demo --server.address=127.0.0.1 --server.port=18767
```

**Linux and macOS (Bash)**

```bash
printf '0\n' > offset-seconds.txt
javac -cp 'BOOT-INF/classes:BOOT-INF/lib/*' -d fixture fixture/RestoreClockConfiguration.java
java -cp 'BOOT-INF/classes:BOOT-INF/lib/*:fixture' es.uclm.sescam.app.RadioApplication \
  --spring.profiles.active=demo --server.address=127.0.0.1 --server.port=18767
```

In a second terminal in the same directory, replace the example time
with five minutes after the actual end you will record. Include the UTC offset
for the hospital date. Apply this after booking and confirmation.

**Windows (PowerShell)**

```powershell
$afterEnd = [DateTimeOffset]::Parse('2026-12-15T10:15:00+01:00')
$seconds = [long][Math]::Ceiling(($afterEnd - [DateTimeOffset]::UtcNow).TotalSeconds)
Set-Content -LiteralPath 'offset-seconds.txt' -Value $seconds -Encoding ascii
```

**Linux and macOS (Bash)**

```bash
set_rehearsal_offset() {
  after_end='2026-12-15T10:15:00+0100'
  if [ "$(uname -s)" = Darwin ]; then
    target_epoch=$(date -j -f '%Y-%m-%dT%H:%M:%S%z' "$after_end" '+%s') || return 1
  else
    target_epoch=$(date -d "$after_end" '+%s') || return 1
  fi
  now_epoch=$(date '+%s') || return 1
  printf '%s\n' "$((target_epoch - now_epoch))" > offset-seconds.tmp || return 1
  mv offset-seconds.tmp offset-seconds.txt
}
set_rehearsal_offset
```

Use the same clock fixture and offset for the loss and restore restarts. The
fixture changes only the rehearsal process. The jar and the release source are
used unchanged.

## Back up and restore

Stop the foreground Java process with Ctrl+C and wait for it to exit before
copying H2. Use a separate terminal in the same rehearsal directory for
the commands below. If another process still has the database open, stop it
before continuing.

1. The release owner keeps configuration backups in `sescam-configuration-backups`
   under their home directory, outside Git and the application's `data` directory.
   The layout is `<backup root>/<configuration>/<run>/radio.mv.db`, with
   `sha256.txt` and `manifest.txt` beside each copy. Use the configuration tag
   as the directory name (for example, `cfg-iter05`). Before the Beta tag exists,
   use `cfg-iter06-candidate` and record the SHA of `release/0.7.0-beta.1`.
   Set the configuration, version and commit in the example to the values for the
   build you are rehearsing. Run the backup, quarantine and restore blocks in the
   same terminal so their variables stay available. If a step reports an error,
   fix it before running the next step.

   **Windows (PowerShell)**

   ```powershell
   $configuration = 'cfg-iter05'
   $version = 'v0.6.0'
   $commit = 'cdb8afe029bcb7ee7aa0adf6a7eba0c22b0fffb9'
   $rehearsalDir = (Get-Location).Path
   $backupRoot = Join-Path $env:USERPROFILE 'sescam-configuration-backups'
   $run = Get-Date -Format 'yyyyMMdd-HHmmss'
   $backupDir = Join-Path (Join-Path $backupRoot $configuration) $run
   if (Test-Path -LiteralPath $backupDir) { throw 'Choose a new backup run directory' }
   New-Item -ItemType Directory -Path $backupDir -Force | Out-Null
   $db = Join-Path $rehearsalDir 'data/radio.mv.db'
   $backup = Join-Path $backupDir 'radio.mv.db'
   Copy-Item -LiteralPath $db -Destination $backup
   $digest = (Get-FileHash -LiteralPath $backup -Algorithm SHA256).Hash.ToLowerInvariant()
   if ((Get-FileHash -LiteralPath $db -Algorithm SHA256).Hash -ne $digest) {
       throw 'Backup checksum mismatch'
   }
   Set-Content -LiteralPath (Join-Path $backupDir 'sha256.txt') -Value $digest -Encoding ascii
   @("configuration=$configuration", "version=$version", "commit=$commit",
     "date=$((Get-Date).ToString('o'))") |
       Set-Content -LiteralPath (Join-Path $backupDir 'manifest.txt') -Encoding ascii
   ```

   **Linux and macOS (Bash)**

   ```bash
   backup_rehearsal_db() {
     configuration='cfg-iter05'
     version='v0.6.0'
     commit='cdb8afe029bcb7ee7aa0adf6a7eba0c22b0fffb9'
     rehearsal_dir=$(pwd -P)
     backup_root="$HOME/sescam-configuration-backups"
     run=$(date '+%Y%m%d-%H%M%S') || return 1
     backup_dir="$backup_root/$configuration/$run"
     (umask 077; mkdir -p "$backup_root/$configuration" && mkdir "$backup_dir") || return 1
     db="$rehearsal_dir/data/radio.mv.db"
     backup="$backup_dir/radio.mv.db"

     sha256() {
       if command -v sha256sum >/dev/null 2>&1; then
         sha256sum "$1" | awk '{print $1}'
       else
         shasum -a 256 "$1" | awk '{print $1}'
       fi
     }

     cp "$db" "$backup" || return 1
     digest=$(sha256 "$backup")
     if [ -z "$digest" ] || [ "$(sha256 "$db")" != "$digest" ]; then
       echo 'Backup checksum mismatch' >&2
       return 1
     fi
     printf '%s\n' "$digest" > "$backup_dir/sha256.txt" || return 1
     printf 'configuration=%s\nversion=%s\ncommit=%s\ndate=%s\n' \
       "$configuration" "$version" "$commit" "$(date '+%Y-%m-%dT%H:%M:%S%z')" > "$backup_dir/manifest.txt"
   }
   backup_rehearsal_db
   ```

2. Simulate loss by moving only the rehearsal database to a different name.
   To make the loss observable, optionally boot once without the file and verify
   the patient's history is empty. Stop that process and move the newly created
   database aside too.

   **Windows (PowerShell)**

   ```powershell
   $quarantine = Join-Path $rehearsalDir "quarantine-$run.mv.db"
   Move-Item -LiteralPath $db -Destination $quarantine
   # After the optional empty boot, use a fresh name for that database:
   # Move-Item -LiteralPath $db -Destination (Join-Path $rehearsalDir "quarantine-empty-$run.mv.db")
   ```

   **Linux and macOS (Bash)**

   ```bash
   quarantine_rehearsal_db() {
     quarantine="$rehearsal_dir/quarantine-$run.mv.db"
     mv "$db" "$quarantine" || return 1
     # After the optional empty boot, use a fresh name for that database:
     # mv "$db" "$rehearsal_dir/quarantine-empty-$run.mv.db"
   }
   quarantine_rehearsal_db
   ```

3. With the application stopped, restore the saved copy to the original path.
   If the file exists because of the optional empty boot, move it aside first.
   Confirm the hash **before** starting the jar because normal startup can change
   the H2 file. Always restore from the untouched archived copy. A jar from
   another configuration can update a database file when it opens it, so a
   file that has been opened by another build is unsuitable as the backup.

   **Windows (PowerShell)**

   ```powershell
   if (Test-Path -LiteralPath $db) { throw 'Move the rehearsal database aside first' }
   Copy-Item -LiteralPath $backup -Destination $db
   $digest = (Get-Content -LiteralPath (Join-Path $backupDir 'sha256.txt') -Raw).Trim()
   if ((Get-FileHash -LiteralPath $db -Algorithm SHA256).Hash -ne $digest) {
       throw 'Restored copy checksum mismatch'
   }
   ```

   **Linux and macOS (Bash)**

   ```bash
   restore_rehearsal_db() {
     if [ -e "$db" ]; then
       echo 'Move the rehearsal database aside first' >&2
       return 1
     fi
     cp "$backup" "$db" || return 1
     digest=$(cat "$backup_dir/sha256.txt") || return 1
     if [ -z "$digest" ] || [ "$(sha256 "$db")" != "$digest" ]; then
       echo 'Restored copy checksum mismatch' >&2
       return 1
     fi
   }
   restore_rehearsal_db
   ```

4. Start the jar for the matching tag or commit from the same directory. Check
   the request and its status as the physician, the appointment as Admissions,
   the execution as the physician, the signed report as the patient and the
   pre-backup audit entries as the administrator. New audit entries from the
   verification are expected. Record the duration from restoring the file to the
   last successful check. Record the date, configuration, commit, checks,
   result, duration and any test clock use in
   [#266](https://github.com/celianunez/2026-ISO2-A1.04/issues/266). Post the Beta
   result in the [gate #267](https://github.com/celianunez/2026-ISO2-A1.04/issues/267).

If the page loads but login or another write returns 500, check the server log
for H2's read-only error. Confirm that the account running Java can write the
restored file and its parent directory. A successful page load alone does not
count as a successful restore.

For D-18 rollback, use the jar rebuilt from the earlier configuration and the
backup saved for that same configuration. A rehearsal on CFG-05 is preparation.
Repeat the steps on the actual Beta candidate before the gate in #267.

## Preparation result on CFG-05

| Item | Result |
| --- | --- |
| Date and configuration | 12 December 2026, Europe/Madrid. `v0.6.0` and `cfg-iter05` both resolve to `cdb8afe029bcb7ee7aa0adf6a7eba0c22b0fffb9`. |
| Setup | Java 17, the release's `demo` profile, file-backed H2, localhost and four fictitious roles. The test clock and shutdown launcher ran outside the release. |
| Loss simulation | The application shut down cleanly. The H2 file was copied and moved aside. A boot without the file showed an empty patient history. |
| Restore | The SHA-256 matched before the restarted process opened the restored file. The request, confirmed appointment, execution, signed report, patient history and all 30 pre-backup audit entries matched the original responses. |
| Time | 41.9 s from restoring the file to the final verification. 129.4 s for the full rehearsal. |
| Outcome | **PASS on CFG-05.** The Beta candidate repeat and independent walkthrough are pending. |

An earlier run inside a restricted Windows execution environment opened the
restored copy in read-only mode. Java reported the file as non-writable in that
environment. The repeat above used normal write access, restored the same type
of backup and passed.
